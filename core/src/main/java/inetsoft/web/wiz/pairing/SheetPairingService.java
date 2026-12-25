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
package inetsoft.web.wiz.pairing;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.*;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SQLBoundTableAssembly;
import inetsoft.uql.asset.TableAssembly;
import inetsoft.uql.asset.VariableAssembly;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.viewsheet.CalcTableVSAssembly;
import inetsoft.uql.viewsheet.EmbeddedTableVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.web.composer.ws.dialog.ExpressionNameSupport;
import inetsoft.web.wiz.binding.CalcTableService;
import inetsoft.web.wiz.viewsheet.PropertyAliases;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.security.SecureRandom;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** Mints and validates single-use, short-TTL pairing codes binding an agent to an open runtime. */
@Service
public class SheetPairingService {
   public static final long TTL_MILLIS = 5 * 60_000L;
   public static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

   /**
    * Stand-in accessor used when no real runtime lookup is available (the legacy/test
    * constructors that predate {@link EditorContext} validation). Every lookup misses, which is
    * only reachable when a caller passes a non-null {@code editorContext} naming an assembly —
    * every existing caller of those constructors passes {@code null}, so this is never exercised
    * in practice; it exists purely so those constructors do not need a real
    * {@code WorksheetService}/{@code ViewsheetService} to satisfy the field.
    */
   private static final SheetDirectAccessor NOT_CONFIGURED = runtimeId -> null;

   /**
    * The wire vocabulary an {@link EditorContext#kind()} may carry, mirroring
    * {@code ScriptTarget.Kind}'s wire names. Kept as an independent list here rather than
    * importing {@code inetsoft.web.wiz.script.ScriptTarget} -- that class already imports
    * {@code PairingException} from this package, and reaching back into it would make the two
    * packages depend on each other in both directions. An unrecognized kind is refused here, at
    * mint time, rather than left to surface later at {@code ScriptTarget.Kind.fromWire}.
    */
   static final List<String> RECOGNIZED_KINDS = List.of(
      "viewsheetOnInit", "viewsheetOnLoad", "assemblyMain", "assemblyOnClick", "calcField",
      "worksheetExpression", "worksheetCondition", "worksheetConditionValue",
      EditorContext.CALC_TABLE_CELL, EditorContext.VS_CONDITION_VALUE,
      EditorContext.DYNAMIC_VALUE, EditorContext.WORKSHEET_VARIABLE_DEFAULT,
      EditorContext.VS_HYPERLINK_EXPRESSION, EditorContext.WORKSHEET_SQL_QUERY);

   /**
    * The refusal for a user without the Free Form SQL permission, on every path that serves the
    * {@code worksheetSqlQuery} kind. One text for a real and a missing table alike, so the refusal
    * cannot be used to probe table names.
    */
   public static final String FREE_FORM_SQL_DENIED =
      "You do not have permission to edit free-form SQL (Visual Composer > Free Form SQL), so " +
      "this editor cannot be paired.";

   /**
    * The two assembly-scoped script kinds (as opposed to viewsheetOnInit/viewsheetOnLoad, which
    * are legitimately whole-viewsheet and name no assembly) -- a blank {@code assembly} for
    * either of these must be refused at mint time, not treated as if it were one of the two
    * whole-viewsheet kinds.
    */
   private static final List<String> ASSEMBLY_REQUIRED_KINDS =
      List.of("assemblyMain", "assemblyOnClick");

   private final ConcurrentHashMap<String, PairingGrant> grants;
   private final SecureRandom random = new SecureRandom();
   private final LongSupplier clock;
   private final SheetDirectAccessor worksheetAccessor;
   private final SheetDirectAccessor viewsheetAccessor;

   /**
    * Used only to read a bound table's source columns for the pending-expression name check;
    * null in the test constructors that have no engine.
    */
   private final WorksheetService worksheetEngine;

   /**
    * Production constructor — Spring injects WorksheetService (WorksheetEngine) and
    * ViewsheetService (ViewsheetEngine), both of which implement SheetDirectAccessor. Used to
    * validate an {@link EditorContext} against the real runtime at mint time.
    */
   @Autowired
   public SheetPairingService(WorksheetService worksheetService, ViewsheetService viewsheetService)
   {
      this(System::currentTimeMillis, asAccessor(worksheetService, "WorksheetService"),
           asAccessor(viewsheetService, "ViewsheetService"), worksheetService);
   }


   /** Back-compat convenience constructor: no editorContext validation is possible. */
   public SheetPairingService() { this(System::currentTimeMillis); }

   SheetPairingService(LongSupplier clock) {
      this(clock, NOT_CONFIGURED, NOT_CONFIGURED);
   }

   /** Test constructor: shares the grants map of an existing service with a different clock. */
   SheetPairingService(LongSupplier clock, SheetPairingService source) {
      this.clock = clock;
      this.grants = source.grants;
      this.worksheetAccessor = source.worksheetAccessor;
      this.viewsheetAccessor = source.viewsheetAccessor;
      this.worksheetEngine = source.worksheetEngine;
   }

   /**
    * Test constructor: accepts SheetDirectAccessor mocks directly, for tests that need to
    * control what {@link EditorContext} validation sees.
    */
   SheetPairingService(LongSupplier clock, SheetDirectAccessor worksheetAccessor,
                       SheetDirectAccessor viewsheetAccessor)
   {
      this(clock, worksheetAccessor, viewsheetAccessor, null);
   }

   private SheetPairingService(LongSupplier clock, SheetDirectAccessor worksheetAccessor,
                               SheetDirectAccessor viewsheetAccessor,
                               WorksheetService worksheetEngine)
   {
      this.clock = clock;
      this.grants = new ConcurrentHashMap<>();
      this.worksheetAccessor = worksheetAccessor;
      this.viewsheetAccessor = viewsheetAccessor;
      this.worksheetEngine = worksheetEngine;
   }

   private static SheetDirectAccessor asAccessor(Object service, String name) {
      if(!(service instanceof SheetDirectAccessor accessor)) {
         throw new IllegalStateException(
            name + " (" + service.getClass().getName() + ") does not implement " +
            "SheetDirectAccessor — SheetPairingService cannot validate an editorContext " +
            "without direct runtime access.");
      }

      return accessor;
   }

   /**
    * Mints a single-use pairing code. When {@code editorContext} is non-null, validates it
    * against the open runtime <em>at mint time</em> — while the user is still looking at the
    * editor that produced it, so the browser can show a real error — rather than deferring the
    * failure to join time, where it would surface to an agent with no way back to the user.
    *
    * @throws PairingException if {@code runtimeId} is blank, or editorContext names an assembly
    *                          (or, for {@code calcField}, a table+field) that the runtime does
    *                          not have.
    */
   public String mint(String runtimeId, String ownerIdentity, String socketSessionId,
                      String socketUserName, SheetType sheetType, EditorContext editorContext)
      throws PairingException
   {
      if(isBlank(runtimeId)) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT, "runtimeId is required");
      }

      if(sheetType == SheetType.COMPOSER) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
                                    "A Composer pairing is minted with mintComposer");
      }

      if(editorContext != null) {
         validateEditorContext(sheetType, runtimeId, ownerIdentity, editorContext);
      }

      String code = newCode();
      grants.put(code, new PairingGrant(code, runtimeId, ownerIdentity, socketSessionId,
                                        socketUserName, clock.getAsLong(), TTL_MILLIS, sheetType,
                                        editorContext, deriveRuntimeKind(sheetType, runtimeId)));
      return code;
   }

   /** The prefix of the {@code runtimeId} a Composer-scope grant and session carry (Bug #82242). */
   public static final String COMPOSER_RUNTIME_PREFIX = "composer:";

   /**
    * Mints a single-use code that pairs the whole Composer browser tab (Bug #82242), not a sheet.
    * The grant is bound to the tab's STOMP socket and owner; its {@code runtimeId} is the sentinel
    * {@code "composer:" + socketSessionId}, which names no runtime.
    *
    * <p>{@code focusedRuntimeId} is the sheet the user is looking at, sent by the page so the
    * join can also hand that sheet to the agent. It is untrusted: it is kept only when it names a
    * design (not portal Viewer) runtime of this same user resolvable on this node, and silently
    * dropped otherwise, so a mint never tells the caller whether someone else's runtime exists.
    *
    * @param tabId   the page's own random id, see {@link PairingGrant.ComposerScope#tabId}
    * @param browser the STOMP principal of the minting page
    * @throws PairingException if {@code socketSessionId} is missing
    */
   public String mintComposer(String ownerIdentity, String socketSessionId, String socketUserName,
                              String tabId, String focusedRuntimeId, Principal browser)
      throws PairingException
   {
      if(isBlank(socketSessionId)) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
                                    "A Composer pairing needs the page's live connection");
      }

      String focusedId = null;
      SheetType focusedType = null;

      if(!isBlank(focusedRuntimeId)) {
         for(SheetType type : List.of(SheetType.VIEWSHEET, SheetType.WORKSHEET)) {
            SheetDirectAccessor accessor =
               type == SheetType.VIEWSHEET ? viewsheetAccessor : worksheetAccessor;
            RuntimeSheet rs = accessor.getSheetDirect(focusedRuntimeId);
            boolean typeOk = type == SheetType.VIEWSHEET ? rs instanceof RuntimeViewsheet
                                                         : rs instanceof RuntimeWorksheet;

            if(!typeOk) {
               continue;
            }

            boolean viewer = rs instanceof RuntimeViewsheet rvs && rvs.isViewer();

            if(!viewer && rs.getUser() != null &&
               PairingUtil.sameLogicalUser(ownerIdentity, rs.getUser()))
            {
               focusedId = focusedRuntimeId;
               focusedType = type;
            }

            break;
         }
      }

      // The sentinel names the page: its tab id survives a reconnect, so a later code from the
      // same tab is recognisably the same Composer; the socket id stands in when none was sent.
      String page = isBlank(tabId) ? socketSessionId : tabId.trim();
      String code = newCode();
      grants.put(code, new PairingGrant(
         code, COMPOSER_RUNTIME_PREFIX + page, ownerIdentity, socketSessionId,
         socketUserName, clock.getAsLong(), TTL_MILLIS, SheetType.COMPOSER, null, null,
         new PairingGrant.ComposerScope(isBlank(tabId) ? null : tabId.trim(), focusedId,
                                        focusedType, browser)));
      return code;
   }

   /**
    * What the runtime is, read once here at mint (defence in depth), so the join does not have to
    * rely on its own lookup, which can be null for a runtime it cannot resolve. A worksheet is never a viewer; a viewsheet is a viewer iff its runtime says so; a
    * viewsheet runtime that cannot be resolved records nothing ({@code null}), and the join then
    * refuses rather than guess.
    */
   private PairingGrant.RuntimeKind deriveRuntimeKind(SheetType sheetType, String runtimeId) {
      if(sheetType == SheetType.WORKSHEET) {
         return PairingGrant.RuntimeKind.DESIGN;
      }

      if(sheetType != SheetType.VIEWSHEET) {
         return null;
      }

      RuntimeSheet rs = viewsheetAccessor.getSheetDirect(runtimeId);

      if(!(rs instanceof RuntimeViewsheet rvs)) {
         return null;
      }

      return rvs.isViewer() ? PairingGrant.RuntimeKind.VIEWER : PairingGrant.RuntimeKind.DESIGN;
   }

   /**
    * Refuses an editorContext naming a location the runtime does not actually have. Named after
    * what was asked for, so the error is useful back in the editor that produced it.
    *
    * <p>Package-private (not {@code private}): {@code SheetSessionService.retarget} (Follow
    * Focus) reuses this exact check before moving a live session's target, rather than
    * re-deriving it -- a retarget to a location the runtime doesn't actually have must fail the
    * same way a mint to one does today, not silently store garbage.
    */
   void validateEditorContext(SheetType sheetType, String runtimeId, String ownerIdentity,
                              EditorContext ctx)
      throws PairingException
   {
      if(isBlank(ctx.kind())) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
                                    "editorContext.kind is required");
      }

      if(!RECOGNIZED_KINDS.contains(ctx.kind())) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "Unknown editorContext.kind: \"" + ctx.kind() + "\". Expected one of " +
            String.join(", ", RECOGNIZED_KINDS) + ".");
      }

      SheetDirectAccessor accessor =
         sheetType == SheetType.VIEWSHEET ? viewsheetAccessor : worksheetAccessor;
      RuntimeSheet rs = accessor.getSheetDirect(runtimeId);

      // Ownership check FIRST, before anything below inspects the runtime's actual content.
      // Without this, a caller could mint against a runtimeId they do not own and learn --
      // from mint's own success/failure -- whether an assembly or calc field of a given name
      // exists on someone else's open sheet. SheetJoinService's equivalent check (its step 3b)
      // runs at JOIN time, which is too late here: mint would already have leaked it via its
      // own success/failure. A null owner (runtime not resolvable on this node) is not treated
      // as a mismatch, mirroring SheetJoinService's own null-owner tolerance.
      if(rs != null) {
         Principal runtimeOwner = rs.getUser();

         if(runtimeOwner != null && !PairingUtil.sameLogicalUser(ownerIdentity, runtimeOwner)) {
            // Deliberately the same message/kind a genuinely missing runtime would produce --
            // never varies with what editorContext asked for, so it cannot become an oracle
            // for what does or doesn't exist on someone else's open sheet.
            throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
               "Runtime not found or expired: " + runtimeId);
         }
      }

      if(EditorContext.CALC_TABLE_CELL.equals(ctx.kind())) {
         validateCalcTableCellContext(rs, ctx);
         return;
      }

      if(EditorContext.VS_CONDITION_VALUE.equals(ctx.kind())) {
         validateVsConditionValueContext(sheetType, rs, ctx);
         return;
      }

      if(EditorContext.DYNAMIC_VALUE.equals(ctx.kind())) {
         validateDynamicValueContext(sheetType, runtimeId, rs, ctx);
         return;
      }

      if(EditorContext.WORKSHEET_VARIABLE_DEFAULT.equals(ctx.kind())) {
         validateWorksheetVariableContext(sheetType, runtimeId, rs, ctx);
         return;
      }

      if(EditorContext.VS_HYPERLINK_EXPRESSION.equals(ctx.kind())) {
         validateHyperlinkContext(sheetType, runtimeId, rs, ctx);
         return;
      }

      if(EditorContext.WORKSHEET_SQL_QUERY.equals(ctx.kind())) {
         // An instance method, unlike its siblings: it needs the Free Form SQL seam.
         validateWorksheetSqlContext(sheetType, runtimeId, rs, ctx);
         return;
      }

      if("calcField".equals(ctx.kind())) {
         // Addressed by (table, name), not by assembly -- Viewsheet.getCalcField is keyed by
         // table. The current browser wiring sends the table name in `assembly` (mirroring
         // ScriptTarget's own assemblyName() javadoc for this kind), so accept that as an alias
         // when `table` itself is absent -- the intent is unambiguous either way.
         String table = !isBlank(ctx.table()) ? ctx.table() : ctx.assembly();
         String name = ctx.name();

         if(isBlank(table) || isBlank(name)) {
            throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
               "editorContext kind 'calcField' requires 'table' (or 'assembly') and 'name'");
         }

         if(!(rs instanceof RuntimeViewsheet rvs)) {
            throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
               "Calculated field not found: " + table + "." + name);
         }

         if(ctx.pending()) {
            // Create flow (New Calculated Field, not yet OK'd): the name is real but was
            // pre-assigned specifically because it does NOT exist on the runtime yet -- validate
            // the owning table instead of the not-yet-created field.
            Worksheet baseWs = rvs.getViewsheet().getBaseWorksheet();

            if(baseWs == null || baseWs.getAssembly(table) == null) {
               throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
                  "Table not found: " + table);
            }

            return;
         }

         if(rvs.getViewsheet().getCalcField(table, name) == null) {
            throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
               "Calculated field not found: " + table + "." + name);
         }

         return;
      }

      if(WORKSHEET_COLUMN_KINDS.contains(ctx.kind())) {
         validateWorksheetColumnContext(rs, ctx, worksheetEngine);
         return;
      }

      String assembly = ctx.assembly();

      if(isBlank(assembly)) {
         if(ASSEMBLY_REQUIRED_KINDS.contains(ctx.kind())) {
            // assemblyMain/assemblyOnClick name a specific assembly's script pane; a blank
            // assembly here previously minted successfully and matched no pane-scoped target
            // (the same false-success failure mode WORKSHEET_COLUMN_KINDS validation above
            // exists to prevent) -- surface it here, at mint time, instead of degrading
            // silently into a whole-sheet-shaped grant.
            throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
               "editorContext kind '" + ctx.kind() + "' requires 'assembly'");
         }

         // Whole-viewsheet script kinds (viewsheetOnInit/viewsheetOnLoad) name no assembly.
         return;
      }

      boolean found = switch(sheetType) {
         case VIEWSHEET -> rs instanceof RuntimeViewsheet rvs && rvs.getViewsheet().getAssembly(assembly) != null;
         case WORKSHEET -> rs instanceof RuntimeWorksheet rws && rws.getWorksheet().getAssembly(assembly) != null;
         case COMPOSER -> false;
      };

      if(!found) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "Assembly not found: " + assembly);
      }
   }

   /**
    * Verifies a {@code vsConditionValue} context: a viewsheet runtime, a {@code "filter"} or
    * {@code "highlight:<name>"} name, and an assembly that has the matching dialog. Nothing finer
    * is checked on purpose -- the value being edited is the user's open dialog draft, which need
    * not exist in the runtime yet (a new condition row, a new or renamed highlight).
    */
   private static void validateVsConditionValueContext(SheetType sheetType, RuntimeSheet rs,
                                                       EditorContext ctx)
      throws PairingException
   {
      if(sheetType != SheetType.VIEWSHEET || !(rs instanceof RuntimeViewsheet rvs) ||
         rvs.getViewsheet() == null)
      {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind 'vsConditionValue' requires a viewsheet runtime");
      }

      if(isBlank(ctx.assembly())) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind 'vsConditionValue' requires 'assembly'");
      }

      EditorContext.VsConditionScope scope = EditorContext.parseVsConditionName(ctx.name());

      if(scope == null) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind 'vsConditionValue' requires 'name' as \"filter\" or " +
            "\"highlight:<highlight name>\", got '" + ctx.name() + "'");
      }

      Assembly a = rvs.getViewsheet().getAssembly(ctx.assembly());

      if(!(a instanceof VSAssembly assembly)) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "Assembly not found: " + ctx.assembly());
      }

      VSAssemblyInfo info = assembly.getVSAssemblyInfo();

      // The same assembly types the Conditions and Highlight dialogs commit to
      // (VSConditionDialogService.setModel / HighlightDialogService.updateHighlights).
      boolean hasDialog = scope.highlight()
         ? info instanceof TableDataVSAssemblyInfo || info instanceof ChartVSAssemblyInfo ||
            info instanceof OutputVSAssemblyInfo
         : (info instanceof DataVSAssemblyInfo || info instanceof OutputVSAssemblyInfo) &&
            !(assembly instanceof EmbeddedTableVSAssembly);

      if(!hasDialog) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "'" + ctx.assembly() + "' has no " + (scope.highlight() ? "highlight" : "condition") +
            " dialog");
      }
   }

   /**
    * Verifies a {@code dynamicValue} context: a viewsheet runtime, an existing assembly, a
    * well-formed name, and a key in the vocabulary of that assembly's CONCRETE type. A vocabulary
    * check, not a state check -- nothing is written by a draft, and the value being edited is the
    * user's open dialog, which the server cannot see.
    *
    * <p>A runtime that is not there gives the same message as one owned by someone else (see the
    * ownership check in {@link #validateEditorContext}), so the two cannot be told apart.
    */
   private static void validateDynamicValueContext(SheetType sheetType, String runtimeId,
                                                   RuntimeSheet rs, EditorContext ctx)
      throws PairingException
   {
      if(sheetType != SheetType.VIEWSHEET) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "kind 'dynamicValue' is not available on a worksheet yet");
      }

      if(rs == null) {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
            "Runtime not found or expired: " + runtimeId);
      }

      if(!(rs instanceof RuntimeViewsheet rvs) || rvs.getViewsheet() == null) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind 'dynamicValue' requires a viewsheet runtime");
      }

      if(isBlank(ctx.assembly())) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind 'dynamicValue' requires 'assembly'");
      }

      String problem = DynamicValueName.problem(ctx.name());

      if(problem != null) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind 'dynamicValue' requires a valid 'name': " + problem);
      }

      Assembly a = rvs.getViewsheet().getAssembly(ctx.assembly());

      if(!(a instanceof VSAssembly)) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "Assembly not found: " + ctx.assembly());
      }

      problem = DynamicValueVocabulary.problem(PropertyAliases.typeKeyOf(a),
                                               DynamicValueName.parse(ctx.name()));

      if(problem != null) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind 'dynamicValue' on '" + ctx.assembly() + "': " + problem);
      }
   }

   /**
    * Verifies a {@code worksheetVariableDefault} context: a worksheet runtime and a variable name.
    * An existing variable must exist on the worksheet; a pending (new) one must NOT, the same
    * rule the Variable Properties dialog applies to its Name field, so a stale name can never
    * alias an unrelated assembly later. Nothing finer: the value is the dialog's draft.
    */
   private static void validateWorksheetVariableContext(SheetType sheetType, String runtimeId,
                                                        RuntimeSheet rs, EditorContext ctx)
      throws PairingException
   {
      Worksheet ws = requireWorksheetDraftContext(sheetType, runtimeId, rs, ctx);

      if(isBlank(ctx.assembly())) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind '" + ctx.kind() + "' requires 'assembly' (the variable's name)");
      }

      if(!isBlank(ctx.name())) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind '" + ctx.kind() + "' takes no 'name'");
      }

      Assembly a = ws.getAssembly(ctx.assembly());

      if(ctx.pending()) {
         if(a != null) {
            throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
               "Name '" + ctx.assembly() + "' is already used by an assembly of this worksheet");
         }
      }
      else if(!(a instanceof VariableAssembly)) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "Variable not found: " + ctx.assembly());
      }
   }

   /**
    * Verifies a {@code worksheetSqlQuery} context. The Free Form SQL permission is checked FIRST,
    * before any lookup, so a user without it cannot tell a real table from a missing one: both get
    * {@link #FREE_FORM_SQL_DENIED}. The principal is the runtime's owner, whom the ownership check
    * in {@link #validateEditorContext} has just proven to be the minting user. A runtime with no
    * owner is denied (fail closed).
    */
   private void validateWorksheetSqlContext(SheetType sheetType, String runtimeId,
                                            RuntimeSheet rs, EditorContext ctx)
      throws PairingException
   {
      if(rs == null) {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
            "Runtime not found or expired: " + runtimeId);
      }

      if(!freeFormSqlAllowed(rs.getUser())) {
         throw new PairingException(PairingException.Kind.USER_MISMATCH, FREE_FORM_SQL_DENIED);
      }

      Worksheet ws = requireWorksheetDraftContext(sheetType, runtimeId, rs, ctx);

      if(isBlank(ctx.assembly())) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind '" + ctx.kind() + "' requires 'assembly' (the query table's name)");
      }

      if(!isBlank(ctx.name())) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind '" + ctx.kind() + "' takes no 'name'");
      }

      Assembly a = ws.getAssembly(ctx.assembly());

      if(ctx.pending()) {
         if(a != null) {
            throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
               "Name '" + ctx.assembly() + "' is already used by an assembly of this worksheet");
         }
      }
      else if(!(a instanceof SQLBoundTableAssembly)) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "Not a SQL-bound table: " + ctx.assembly());
      }
   }

   /**
    * Whether {@code user} holds the Free Form SQL permission (Visual Composer > Free Form SQL).
    * The single seam every path of the {@code worksheetSqlQuery} kind goes through, overridable so
    * a test can inject allow/deny without a security engine. Fails closed: no user, no security
    * engine or any exception means no.
    */
   boolean freeFormSqlAllowed(Principal user) {
      return isFreeFormSqlAllowed(user);
   }

   /**
    * The production check behind {@link #freeFormSqlAllowed}, shared with the worksheet package's
    * own seam so the two cannot drift apart.
    */
   public static boolean isFreeFormSqlAllowed(Principal user) {
      if(user == null) {
         return false;
      }

      try {
         return SecurityEngine.getSecurity()
            .checkPermission(user, ResourceType.FREE_FORM_SQL, "*", ResourceAction.ACCESS);
      }
      catch(Exception ex) {
         return false;
      }
   }

   /** The worksheet of a worksheet-only draft kind, or the error naming what was wrong. */
   private static Worksheet requireWorksheetDraftContext(SheetType sheetType, String runtimeId,
                                                         RuntimeSheet rs, EditorContext ctx)
      throws PairingException
   {
      if(rs == null) {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
            "Runtime not found or expired: " + runtimeId);
      }

      if(sheetType != SheetType.WORKSHEET || !(rs instanceof RuntimeWorksheet rws) ||
         rws.getWorksheet() == null)
      {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind '" + ctx.kind() + "' requires a worksheet runtime");
      }

      return rws.getWorksheet();
   }

   /**
    * Verifies a {@code vsHyperlinkExpression} context: a viewsheet runtime, an existing assembly,
    * a well-formed region name and a region that exists on that assembly's type. Nothing finer is
    * checked on purpose -- the value being edited is the user's open Hyperlink dialog draft.
    */
   private static void validateHyperlinkContext(SheetType sheetType, String runtimeId,
                                                RuntimeSheet rs, EditorContext ctx)
      throws PairingException
   {
      if(rs == null) {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
            "Runtime not found or expired: " + runtimeId);
      }

      if(sheetType != SheetType.VIEWSHEET || !(rs instanceof RuntimeViewsheet rvs) ||
         rvs.getViewsheet() == null)
      {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind 'vsHyperlinkExpression' requires a viewsheet runtime");
      }

      if(isBlank(ctx.assembly())) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind 'vsHyperlinkExpression' requires 'assembly'");
      }

      String problem = HyperlinkRegionName.problem(ctx.name());

      if(problem != null) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind 'vsHyperlinkExpression' requires a valid 'name': " + problem);
      }

      Assembly a = rvs.getViewsheet().getAssembly(ctx.assembly());

      if(!(a instanceof VSAssembly)) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "Assembly not found: " + ctx.assembly());
      }

      HyperlinkRegionName region = HyperlinkRegionName.parse(ctx.name());
      Set<String> types = HyperlinkRegionName.typesOf(region.form());
      String type = PropertyAliases.typeKeyOf(a);

      if(!types.contains(type)) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "'" + ctx.name() + "' is not available on " + article(type) + " " + type +
            "; it applies to " + String.join(", ", new TreeSet<>(types)) + " only");
      }
   }

   private static String article(String type) {
      return type != null && !type.isEmpty() && "aeiou".indexOf(type.charAt(0)) >= 0 ? "an" : "a";
   }

   /**
    * Verifies a {@code calcTableCell} context: a calc table of this viewsheet, a strict
    * {@code "row,col"} name, a coordinate inside the cell grid, and not a cell a merge has
    * swallowed (a write there never reaches the anchor; the dialog edits the anchor).
    */
   private static void validateCalcTableCellContext(RuntimeSheet rs, EditorContext ctx)
      throws PairingException
   {
      int[] cell = EditorContext.parseCellName(ctx.name());

      if(isBlank(ctx.assembly()) || cell == null) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind 'calcTableCell' requires 'assembly' (the calc table) and 'name' " +
            "as \"row,col\" (e.g. \"2,1\"), got name '" + ctx.name() + "'");
      }

      Assembly a = rs instanceof RuntimeViewsheet rvs && rvs.getViewsheet() != null
         ? rvs.getViewsheet().getAssembly(ctx.assembly()) : null;

      if(!(a instanceof CalcTableVSAssembly calc) ||
         !(calc.getInfo() instanceof CalcTableVSAssemblyInfo info) ||
         info.getTableLayout() == null)
      {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "Calc table not found: " + ctx.assembly());
      }

      try {
         CalcTableService.requireInGrid(info.getTableLayout(), cell[0], cell[1]);
         CalcTableService.requireNotMerged(info.getTableLayout(), cell[0], cell[1]);
      }
      catch(IllegalArgumentException e) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT, e.getMessage());
      }
   }

   /**
    * The worksheet kinds addressed by (table, field) rather than by assembly alone --
    * exactly like {@code calcField}, and validated the same way (whole-branch review finding 3).
    *
    * <p>Before this, these fell through to the generic "does the assembly exist" branch, which
    * neither requires nor verifies {@code name}. "New expression column" opens the formula editor
    * with no {@code formulaName}, so the mint carried no name; the mint SUCCEEDED, {@code status}
    * reported a healthy pane-scoped session, and then {@code PaneScopeService.matchesGrant}
    * compared the grant's null name against every target's non-blank one and refused all of them
    * with {@code 'Query1.null'}. A false success at mint is the exact failure mode moving this
    * validation to mint time existed to prevent -- the user is still looking at the editor here
    * and can be told; an agent hitting it later cannot get back to them.
    */
   private static final List<String> WORKSHEET_COLUMN_KINDS =
      List.of("worksheetExpression", "worksheetCondition", "worksheetConditionValue");

   /**
    * Verifies a {@code worksheetExpression}/{@code worksheetCondition}/
    * {@code worksheetConditionValue} context names a column that actually exists, mirroring the
    * {@code calcField} branch against the {@link TableAssembly}'s own column selection.
    *
    * <p>{@code worksheetExpression} is checked against EXPRESSION columns specifically, matching
    * on the same {@code ExpressionRef} name/attribute pair {@code WorksheetScriptService} reads
    * and writes through, so a grant cannot be minted for a location that service would then
    * refuse. {@code worksheetCondition} and {@code worksheetConditionValue} are checked against
    * any column, since adding a condition to a field that has none yet is legitimate.
    */
   private static void validateWorksheetColumnContext(RuntimeSheet rs, EditorContext ctx,
                                                      WorksheetService worksheetEngine)
      throws PairingException
   {
      // Same `table`-or-`assembly` alias the calcField branch accepts, and for the same reason:
      // the browser sends the table name in `assembly`, mirroring ScriptTarget.assemblyName().
      String table = !isBlank(ctx.table()) ? ctx.table() : ctx.assembly();
      String name = ctx.name();

      if(isBlank(table) || isBlank(name)) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "editorContext kind '" + ctx.kind() + "' requires 'table' (or 'assembly') and " +
            "'name' -- a grant with no column name matches no target, so pairing here would " +
            "report success and then refuse every edit.");
      }

      Assembly a = rs instanceof RuntimeWorksheet rws && rws.getWorksheet() != null
         ? rws.getWorksheet().getAssembly(table) : null;

      if(!(a instanceof TableAssembly t)) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "Table not found: " + table);
      }

      if(ctx.pending() && "worksheetExpression".equals(ctx.kind())) {
         // Create flow (Create Expression, not yet OK'd): the name was pre-assigned precisely
         // because the column does not exist yet, so validate the table (above) and that the name
         // is still unused, with the same rules the OK path applies -- a stale name must not
         // later alias an unrelated column.
         ColumnSelection source = rs instanceof RuntimeWorksheet rws
            ? ExpressionNameSupport.sourceColumns(worksheetEngine, rws, t) : null;

         if(ExpressionNameSupport.isTaken(name, t.getColumnSelection(), source)) {
            throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
               "Column '" + name + "' already exists on '" + table + "'; a pending (new) " +
               "expression needs an unused name.");
         }

         return;
      }

      boolean found = "worksheetExpression".equals(ctx.kind())
         ? hasExpressionColumn(t, name) : hasColumn(t, name);

      if(!found) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            ("worksheetExpression".equals(ctx.kind())
               ? "Expression column not found: " : "Column not found: ") + table + "." + name);
      }
   }

   /** Matches on the same {@code ExpressionRef} name/attribute pair the read/write side uses. */
   private static boolean hasExpressionColumn(TableAssembly t, String name) {
      ColumnSelection cs = t.getColumnSelection(false);

      for(int i = 0; i < cs.getAttributeCount(); i++) {
         if(cs.getAttribute(i) instanceof ColumnRef cr &&
            cr.getDataRef() instanceof ExpressionRef er &&
            (name.equals(er.getName()) || name.equals(er.getAttribute())))
         {
            return true;
         }
      }

      return false;
   }

   private static boolean hasColumn(TableAssembly t, String name) {
      ColumnSelection cs = t.getColumnSelection(false);

      for(int i = 0; i < cs.getAttributeCount(); i++) {
         DataRef ref = cs.getAttribute(i);

         if(name.equals(ref.getName()) || name.equals(ref.getAttribute())) {
            return true;
         }
      }

      return false;
   }

   private static boolean isBlank(String s) {
      return s == null || s.isBlank();
   }

   /** Non-destructive lookup. Returns null if absent or expired. */
   public PairingGrant peek(String code) {
      if(code == null) {
         return null;
      }

      PairingGrant g = grants.get(code);
      return (g == null || g.isExpired(clock.getAsLong())) ? null : g;
   }

   /** Single-use: removes and returns the grant, or null if absent/expired. */
   public PairingGrant consume(String code) {
      if(code == null) {
         return null;
      }

      PairingGrant g = grants.remove(code);
      return (g == null || g.isExpired(clock.getAsLong())) ? null : g;
   }

   /**
    * Revokes {@code owner}'s unredeemed Composer codes of the page {@code tabId} (the Composer's
    * Disconnect button): a code the user showed must not outlive their decision. A code minted
    * without a tab id is named by its socket, so it is matched by {@code socketSessionId} too.
    *
    * @return how many codes were revoked
    */
   public int revokeComposerGrants(String owner, String tabId, String socketSessionId) {
      if(owner == null) {
         return 0;
      }

      int before = grants.size();
      grants.values().removeIf(g -> g.sheetType() == SheetType.COMPOSER &&
         owner.equals(g.ownerIdentity()) &&
         (g.composer() != null && g.composer().tabId() != null &&
             g.composer().tabId().equals(tabId) ||
          socketSessionId != null && socketSessionId.equals(g.socketSessionId())));
      return Math.max(0, before - grants.size());
   }

   @Scheduled(fixedDelay = 10 * 60_000)
   void evictExpired() {
      long now = clock.getAsLong();
      grants.values().removeIf(g -> g.isExpired(now));
   }

   private String newCode() {
      StringBuilder sb = new StringBuilder(8);
      for (int i = 0; i < 8; i++) {
         sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
      }
      return sb.toString();
   }
}
