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
import inetsoft.report.internal.Util;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XValueNode;
import inetsoft.web.wiz.worksheet.model.WorksheetModel;
import inetsoft.web.wiz.worksheet.model.WorksheetPropertiesModel;
import org.springframework.stereotype.Service;

import java.awt.Point;
import java.util.*;

/**
 * Reads a live {@link RuntimeWorksheet} and produces a structured
 * {@link WorksheetModel} DTO suitable for agent consumption.
 *
 * <p>The service has no injected dependencies; it operates purely on the
 * {@link RuntimeWorksheet} passed to {@link #read(RuntimeWorksheet)}.</p>
 */
@Service
public class WorksheetReadService {

   /**
    * Reads all table assemblies in the supplied runtime worksheet and returns
    * a {@link WorksheetModel} describing their columns, joins, filters,
    * aggregates, and sort directives.
    *
    * @param rws the live runtime worksheet; must not be {@code null}
    * @return a fully-populated worksheet model
    */
   public WorksheetModel read(RuntimeWorksheet rws) {
      Worksheet ws = rws.getWorksheet();
      Assembly[] assemblies = ws.getAssemblies();
      String primaryName = ws.getPrimaryAssemblyName();

      List<WorksheetModel.TableModel> tables = new ArrayList<>();
      List<WorksheetModel.VariableModel> variables = new ArrayList<>();
      List<WorksheetModel.NamedGroupModel> namedGroups = new ArrayList<>();
      List<WorksheetModel.MirrorModel> mirrors = new ArrayList<>();

      for(Assembly assembly : assemblies) {
         if(assembly instanceof TableAssembly t) {
            boolean primary = t.getName().equals(primaryName);
            tables.add(readTable(t, primary));
         }
         else if(assembly instanceof DefaultVariableAssembly dva) {
            variables.add(readVariable(dva, dva.getName().equals(primaryName)));
         }
         else if(assembly instanceof DefaultNamedGroupAssembly nga) {
            namedGroups.add(readNamedGroup(nga, nga.getName().equals(primaryName)));
         }
         else if(assembly instanceof MirrorAssembly mirror) {
            // MirrorVariable/NamedGroup/Condition/DateRange assemblies are not subtypes of the
            // Default* classes above; a table mirror is a TableAssembly and is read as one.
            mirrors.add(readMirror(assembly, mirror, assembly.getName().equals(primaryName)));
         }
      }

      return new WorksheetModel(tables, variables, namedGroups, mirrors,
                                primaryName, readMaxColumns());
   }

   /**
    * The organization's column limit, or {@code null} when the setting cannot be read. A
    * non-numeric {@code max.col.count} makes {@code Util.getOrganizationMaxColumn} throw, and that
    * must cost the model only this one informational field, not the whole worksheet read.
    */
   private static Integer readMaxColumns() {
      try {
         return Util.getOrganizationMaxColumn();
      }
      catch(NumberFormatException e) {
         return null;
      }
   }

   /**
    * Reads the worksheet's own properties -- the four fields behind the Composer's
    * Worksheet Property dialog.
    *
    * <p>The alias and description fallbacks are copied deliberately from
    * {@code WorksheetOptionPaneModel(RuntimeWorksheet)}: the {@link WorksheetInfo} value wins and
    * the {@link AssetEntry} is only consulted when it is {@code null}. Reading them any other way
    * would let this endpoint disagree with what the dialog shows the user for the same sheet.
    * The properties POST writes {@link WorksheetInfo}, i.e. the side that wins here, so a value
    * set through the agent is the value the dialog displays.</p>
    *
    * @param rws the live runtime worksheet; must not be {@code null}
    * @return the sheet's name, alias, description and data-source flag
    */
   public WorksheetPropertiesModel readProperties(RuntimeWorksheet rws) {
      WorksheetInfo winfo = rws.getWorksheet().getWorksheetInfo();
      AssetEntry entry = rws.getEntry();

      String alias = winfo.getAlias() != null ? winfo.getAlias() : entry.getAlias();
      String description = winfo.getDescription() != null
         ? winfo.getDescription() : entry.getProperty("description");

      return new WorksheetPropertiesModel(
         entry.getName(), alias, description, entry.isReportDataSource());
   }

   // -------------------------------------------------------------------------
   // Mirrors
   // -------------------------------------------------------------------------

   private WorksheetModel.MirrorModel readMirror(Assembly assembly, MirrorAssembly mirror,
                                                 boolean primary) {
      return new WorksheetModel.MirrorModel(
         assembly.getName(), WorksheetEditService.Editor.assemblyKind(assembly),
         WorksheetEditService.Editor.mirrorSource(mirror), outerScope(mirror),
         mirror.isOuterMirror(), mirror.isAutoUpdate(), primary);
   }

   private static String outerScope(MirrorAssembly mirror) {
      AssetEntry entry = mirror.getEntry();

      if(!mirror.isOuterMirror() || entry == null || entry.getPath() == null) {
         return null;
      }

      return entry.getScope() == AssetRepository.USER_SCOPE ? "user" : "global";
   }

   /**
    * Where a visible table mirror was copied from, or {@code null} when it is not a
    * cross-worksheet mirror. A mirror's hidden copies are skipped: a nested mirror's copy is
    * itself an outer mirror pointing at the next worksheet down, and reporting that on a row the
    * caller cannot touch would read as a second mirror. The path is the stored entry's, never
    * decoded from the copy's {@code OUTER_} name, which can disagree after a rename.
    */
   private static WorksheetModel.MirrorOf readMirrorOf(TableAssembly t) {
      if(!(t instanceof MirrorTableAssembly m) || m.isOuter() || !m.isOuterMirror()) {
         return null;
      }

      AssetEntry entry = m.getEntry();

      if(entry == null || entry.getPath() == null) {
         return null;
      }

      boolean user = entry.getScope() == AssetRepository.USER_SCOPE;
      IdentityID owner = user ? entry.getUser() : null;
      return new WorksheetModel.MirrorOf(entry.getPath(), user ? "user" : "global",
                                         owner == null ? null : owner.getName());
   }

   private static Boolean hidden(Assembly assembly) {
      return assembly instanceof WSAssembly ws && ws.isOuter() ? Boolean.TRUE : null;
   }

   // -------------------------------------------------------------------------
   // Table
   // -------------------------------------------------------------------------

   private WorksheetModel.TableModel readTable(TableAssembly t, boolean primary) {
      String name = t.getName();
      String type = tableType(t);
      List<WorksheetModel.ColumnModel> columns = readColumns(t);
      List<WorksheetModel.JoinModel> joins = readJoins(t);
      List<WorksheetModel.FilterModel> preConditions =
         readConditions(t.getPreConditionList());
      List<WorksheetModel.FilterModel> postConditions =
         readConditions(t.getPostConditionList());
      List<WorksheetModel.FilterModel> rankingConditions =
         readConditions(t.getRankingConditionList(), t.getAggregateInfo());
      List<WorksheetModel.FilterModel> mvUpdatePreConditions =
         readConditions(t.getMVUpdatePreConditionList());
      List<WorksheetModel.FilterModel> mvUpdatePostConditions =
         readConditions(t.getMVUpdatePostConditionList());
      List<WorksheetModel.FilterModel> mvDeletePreConditions =
         readConditions(t.getMVDeletePreConditionList());
      List<WorksheetModel.FilterModel> mvDeletePostConditions =
         readConditions(t.getMVDeletePostConditionList());
      WorksheetModel.AggregateModel aggregates = readAggregates(t);
      List<WorksheetModel.SortModel> sorts = readSorts(t);

      Point offset = t.getPixelOffset();
      int maxRows = t.getMaxRows();

      return new WorksheetModel.TableModel(
         name, type, columns, joins,
         readSources(t), readConcatType(t), readConcatDistinct(t), readConcatCompatible(t),
         readAutoUpdate(t),
         preConditions, postConditions, rankingConditions,
         aggregates, sorts, primary,
         t.getDescription(),
         // Anything <= 0 is "no limit" -- the engine applies one only when it is positive -- so
         // -1 and 0 both report null rather than reading back as a limit of -1 or of zero rows.
         // Note this is the effective limit, capped by query.runtime.maxrow; see TableModel.
         maxRows <= 0 ? null : maxRows,
         t.isDistinct(), t.isSQLMergeable(), t.isVisibleTable(), tableMode(t),
         offset == null ? null : offset.x, offset == null ? null : offset.y,
         readReferencedVariables(t),
         mvUpdatePreConditions, mvUpdatePostConditions,
         mvDeletePreConditions, mvDeletePostConditions,
         t.isMVForceAppendUpdates(), hidden(t), readMirrorOf(t));
   }

   /**
    * The worksheet variables this table's SQL or conditions reference, declared and undeclared
    * alike. {@link TableAssembly#getAllVariables()} is overridden by {@link SQLBoundTableAssembly}
    * to resolve a SQL-bound table's actual name-placeholder tokens (via
    * {@code XDataService.getQueryParameters} plus its WHERE/HAVING scan); every other table type
    * falls back to {@link AbstractTableAssembly}'s condition-derived variables, aggregated
    * recursively across upstream sources for a join, concat or mirror table -- neither is a regex
    * over the SQL text, so this can never disagree with what {@code add_sql_query}'s own
    * undeclared-variable detection reports for the same query.
    */
   private List<String> readReferencedVariables(TableAssembly t) {
      UserVariable[] vars = t.getAllVariables();

      if(vars == null || vars.length == 0) {
         return Collections.emptyList();
      }

      LinkedHashSet<String> names = new LinkedHashSet<>();

      for(UserVariable var : vars) {
         if(var != null && var.getName() != null) {
            names.add(var.getName());
         }
      }

      return new ArrayList<>(names);
   }

   // -------------------------------------------------------------------------
   // Composition — which assemblies a table is built from
   // -------------------------------------------------------------------------

   /**
    * The assemblies this table is built from, in order.
    *
    * <p>Order is not cosmetic. A concatenation takes its entire column list from its first
    * subtable alone — {@link ConcatenatedTableAssembly#getDefaultColumnSelection} walks
    * {@code subtables[0]}'s columns and consults the rest only to merge numeric types, by
    * position — so the first entry is what decides the shape, and for a MINUS the order decides
    * which table is subtracted from which. Reporting the names without their order would be
    * useless for both.</p>
    *
    * <p>Covers every kind of table built on another: {@link ComposedTableAssembly} declares
    * {@code getTableNames()} and joins, concatenations, mirrors, rotates and unpivots all implement
    * it. Branching on {@link CompositeTableAssembly} instead would miss rotates and unpivots, which
    * extend {@code ComposedTableAssembly} directly and would then be reported as having no sources
    * at all. It matters most for cross and merge joins, which carry no join predicates and therefore
    * report an empty {@code joins} list — nothing else in the model distinguishes those from a table
    * with no sources.</p>
    *
    * <p>Empty for a table whose source has since been deleted: {@code getTableNames()} resolves the
    * name against the worksheet, so a dangling reference reports nothing rather than a name that no
    * longer exists.</p>
    */
   private List<String> readSources(TableAssembly t) {
      if(!(t instanceof ComposedTableAssembly composed)) {
         return List.of();
      }

      String[] names = composed.getTableNames();

      if(names == null) {
         return List.of();
      }

      // MirrorTableAssembly.getTableNames() wraps its source name without checking it, so a
      // half-initialized mirror can produce a null entry — and List.of rejects those outright.
      return Arrays.stream(names).filter(Objects::nonNull).toList();
   }

   /**
    * {@code UNION}, {@code INTERSECT} or {@code MINUS} for a concatenation, {@code "MIXED"} when its
    * pairs do not all use the same operation, {@code null} for anything else.
    *
    * <p>The three behave very differently — adding a source to a UNION can add rows while adding
    * one to an INTERSECT can only remove them — so a caller reasoning about a concatenation needs
    * to know which it is looking at.</p>
    *
    * <p>One operation is held per <em>adjacent pair</em> of subtables, and Composer sets it per
    * connection, so {@code A UNION B MINUS C} is a legal assembly. Reporting the first pair's
    * operation as though it described the whole thing would hand the caller a confidently wrong
    * answer, which is worse than none — hence {@code "MIXED"}. The individual per-pair operations
    * are deliberately not exposed: no agent tool sets them separately — both
    * {@code add_concatenation} and {@code edit_concatenation} (see
    * {@code WorksheetEditService.Editor#editConcatenation}) apply one operation to every pair,
    * the latter silently flattening a pre-existing {@code "MIXED"} assembly to a single value —
    * so naming which pair is which would not let a caller act on it.</p>
    */
   private String readConcatType(TableAssembly t) {
      if(!(t instanceof ConcatenatedTableAssembly concat)) {
         return null;
      }

      Set<String> operations = new LinkedHashSet<>();
      String[] names = concat.getTableNames();

      // Bound by the SUBTABLES, not by getOperatorCount(): that reports the operator map's size
      // while getOperator(int) indexes the subtable names, so the two disagree the moment the map
      // holds a pair that is not adjacent, and iterating the count reads past the end of the
      // names. One malformed assembly must not cost the caller every other table in the
      // worksheet -- this is the call it makes to find out what is wrong. getOperator returns
      // null for a pair with nothing stored, which concatOperation already handles.
      int pairs = names == null ? 0 : names.length - 1;

      for(int i = 0; i < pairs; i++) {
         operations.add(concatOperation(concat.getOperator(i)));
      }

      if(operations.isEmpty()) {
         return null;
      }

      // One operation, and it was recognized — otherwise the pairs disagree, or the single
      // operation is not a concatenation at all and reports nothing rather than a guess.
      return operations.size() == 1 ? operations.iterator().next() : "MIXED";
   }

   /**
    * The concatenation operation a single pair uses, or {@code null} if it is not one of the three.
    */
   private String concatOperation(TableAssemblyOperator operator) {
      if(operator == null) {
         return null;
      }

      // getKeyOperator() never returns null: with no operator marked as the key one it synthesizes
      // a JOIN, which falls through to null below.
      return switch(operator.getKeyOperator().getOperation()) {
         case TableAssemblyOperator.UNION -> "UNION";
         case TableAssemblyOperator.INTERSECT -> "INTERSECT";
         case TableAssemblyOperator.MINUS -> "MINUS";
         default -> null;
      };
   }

   /**
    * Whether a concatenation's pairs de-duplicate rows ({@code UNION} vs. {@code UNION ALL}), or
    * {@code null} if it is not a concatenation, has no pairs, or its pairs disagree.
    *
    * <p>Mirrors {@link #readConcatType}'s exact shape: one value is held per adjacent pair, and
    * {@code null} on disagreement rather than guessing from the first pair, for the same reason —
    * {@code editConcatenation} (see {@code WorksheetEditService.Editor#editConcatenation}) sets one
    * value across every pair, so a caller cannot act on which pair disagrees even if this reported
    * it. Unlike {@code concatType}, there is no {@code "MIXED"} sentinel here: {@code Boolean} has
    * no three-state slot, so disagreement reads the same as "not present" — {@code null} — matching
    * the nullable-when-ambiguous convention this model already uses elsewhere (e.g.
    * {@link #readConcatCompatible}).</p>
    */
   private Boolean readConcatDistinct(TableAssembly t) {
      if(!(t instanceof ConcatenatedTableAssembly concat)) {
         return null;
      }

      Set<Boolean> distinctFlags = new LinkedHashSet<>();
      String[] names = concat.getTableNames();
      int pairs = names == null ? 0 : names.length - 1;

      for(int i = 0; i < pairs; i++) {
         TableAssemblyOperator operator = concat.getOperator(i);

         if(operator != null) {
            distinctFlags.add(operator.getKeyOperator().isDistinct());
         }
      }

      return distinctFlags.size() == 1 ? distinctFlags.iterator().next() : null;
   }

   /**
    * For a concatenation, whether its sources line up by type as well as by count; {@code null} for
    * anything else.
    *
    * <p>Sources are combined by position, so a pair that lines up numerically but not by type
    * produces a column carrying two unrelated kinds of value — and it renders as an ordinary column
    * and reports no error anywhere. Composer computes this same predicate and draws it as a warning
    * on the connection ({@code ConcatenatedTableAssemblyModel.concatenationWarning}), and
    * {@code add_concatenation} now refuses to build one, so reading it here is the only way an agent
    * can see the problem in a concatenation it did not create.</p>
    */
   private Boolean readConcatCompatible(TableAssembly t) {
      if(!(t instanceof ConcatenatedTableAssembly concat)) {
         return null;
      }

      // getTableAssemblies() returns null once any subtable has gone missing from the worksheet,
      // and tableAssembliesAreCompatible() would then throw. Reading one dangling concatenation
      // must not fail the read for the whole worksheet.
      return concat.getTableAssemblies() == null ? null : concat.tableAssembliesAreCompatible();
   }

   /**
    * A mirror's <b>effective</b> auto-update flag, or {@code null} for anything that is not a
    * mirror.
    *
    * <p>Effective, not stored: {@code MirrorAssemblyImpl} answers {@code auto || !isOuterMirror()},
    * so a mirror whose source lives in the same worksheet always reports {@code true} however the
    * flag was set. Settable through the agent API but, until now, not readable through it — so a
    * caller had no way to tell whether a mirror it did not create is tracking its source.</p>
    */
   private Boolean readAutoUpdate(TableAssembly t) {
      return t instanceof MirrorTableAssembly mirror ? mirror.isAutoUpdate() : null;
   }

   /**
    * The table's display mode, in four of the five words {@code set_table_mode} accepts --
    * {@code live}, {@code full}, {@code detail} and {@code edit}. The fifth, {@code default},
    * is not a state and never appears here; see the note below.
    *
    * <p>No field stores it: the mode is a combination of {@code liveData}, {@code runtime} and
    * {@code editMode}, and {@code set_table_mode} writes all three per mode. Deriving it here is
    * what lets a caller read back what it just set — without this, the write is verifiable only by
    * its side effects, which is what left case 1.19 unable to round-trip.
    *
    * <p>Checked in the order the writer distinguishes them: {@code edit} owns editMode, and among
    * the live modes only {@code live} sets runtime, so live-without-runtime reads as
    * {@code detail}.
    *
    * <p><b>This reports the resulting state, not the word that was written, and the two can
    * differ.</b> {@code set_table_mode("live")} sets runtime from {@code isRuntimeSelected()},
    * so on a table whose runtime selection is off it lands in the same state as
    * {@code "detail"} and reads back as {@code detail}. Likewise {@code "default"} is not a
    * state of its own — the writer resolves it to live for an embedded table and metadata for a
    * bound one — so it reads back as {@code detail} or {@code full}. Neither is a lost write;
    * both are the mode the table is actually in. A caller wanting to confirm a specific word was
    * honoured should compare states, not strings.
    */
   private String tableMode(TableAssembly t) {
      if(t.isEditMode()) {
         return "edit";
      }

      if(t.isLiveData()) {
         return t.isRuntime() ? "live" : "detail";
      }

      return "full";
   }

   private String tableType(TableAssembly t) {
      // The snapshot check MUST stay ahead of the EmbeddedTableAssembly branch:
      // SnapshotEmbeddedTableAssembly extends it, so reordering these two silently
      // collapses the distinction again and an agent can no longer tell, before a
      // write, that it is looking at a table whose cell/row edits are refused.
      if(t instanceof SnapshotEmbeddedTableAssembly) {
         return "EMBEDDED_SNAPSHOT";
      }
      else if(t instanceof EmbeddedTableAssembly) {
         return "EMBEDDED";
      }
      else if(t instanceof AbstractJoinTableAssembly) {
         return "JOIN";
      }
      else if(t instanceof MirrorTableAssembly) {
         return "MIRROR";
      }
      else if(t instanceof UnpivotTableAssembly) {
         return "UNPIVOT";
      }
      else if(t instanceof RotatedTableAssembly) {
         return "ROTATED";
      }
      else if(t instanceof ConcatenatedTableAssembly) {
         return "CONCAT";
      }
      else {
         return "TABLE";
      }
   }

   // -------------------------------------------------------------------------
   // Columns
   // -------------------------------------------------------------------------

   private List<WorksheetModel.ColumnModel> readColumns(TableAssembly t) {
      // A grouped/aggregated table's private (pre-aggregation) selection keeps the original
      // column definitions, while its public selection is regenerated from the AggregateInfo and
      // reflects the query's actual output (correct alias, correct computed type) — the same
      // public view list_bindable_fields/preview_worksheet_data already read. Reading the private
      // selection unconditionally here is what made read_worksheet_model disagree with them.
      ColumnSelection cs = t.getColumnSelection(t.isAggregate());

      if(cs == null) {
         return Collections.emptyList();
      }

      List<WorksheetModel.ColumnModel> columns = new ArrayList<>();
      int count = cs.getAttributeCount();
      // Bug #78896: a concatenation's stored type is its first subtable's, not the merged type
      // its rows carry.
      ColumnSelection merged = WorksheetMutationSupport.mergedSubtableSelection(t);

      for(int i = 0; i < count; i++) {
         DataRef ref = cs.getAttribute(i);

         if(ref == null) {
            continue;
         }

         if(ref instanceof ColumnRef cr) {
            columns.add(readColumn(t, cr, merged));
         }
      }

      return columns;
   }

   private WorksheetModel.ColumnModel readColumn(TableAssembly t, ColumnRef ref,
                                                 ColumnSelection merged)
   {
      String name = ref.getAttribute();
      String type = ref.getTypeNode() != null ? ref.getTypeNode().getType() : null;

      if(type != null) {
         type = WorksheetMutationSupport.columnType(t, ref, t.isAggregate(), merged);
         type = aggregateMetadataType(t, ref, type);
      }

      String alias = ref.getAlias();
      String expression = null;
      String description = ref.getDescription();

      if(ref.isExpression() && ref.getDataRef() instanceof ExpressionRef exprRef) {
         expression = exprRef.getExpression();
      }

      WorksheetModel.RangeOptionsModel rangeOptions = null;

      if(ref.getDataRef() instanceof NumericRangeRef numeric &&
         numeric.getValueRangeInfo() != null)
      {
         ValueRangeInfo info = numeric.getValueRangeInfo();
         InclusiveType inclusive = info.getInclusiveType();
         rangeOptions = new WorksheetModel.RangeOptionsModel(
            info.isShowBottomValue(), info.isShowTopValue(), inclusive == InclusiveType.UPPER,
            inclusive == InclusiveType.NONE ? inclusive.name() : null);
      }

      return new WorksheetModel.ColumnModel(name, type, alias, expression, description,
                                            ref.isVisible(), rangeOptions);
   }

   /**
    * Bug #79734: a grouped table's output column type flips between the AggregateInfo metadata
    * (Sum is a double, Count an integer) and the executed result (a Sum over an integer column
    * comes back as an integer), depending on which of them last rebuilt the public selection.
    * Always report the AggregateInfo type, the one {@code setColumnSelection} builds the
    * selection with. Concatenations keep the merged-subtable type {@code columnType} resolves,
    * and a crosstab's output columns are pivoted at runtime.
    */
   private static String aggregateMetadataType(TableAssembly t, ColumnRef ref, String type) {
      if(!t.isAggregate() || t instanceof ConcatenatedTableAssembly) {
         return type;
      }

      AggregateInfo info = t.getAggregateInfo();

      if(info == null || info.isEmpty() || info.isCrosstab()) {
         return type;
      }

      GroupRef group = info.getGroup(ref);

      if(group != null) {
         return group.getDataType();
      }

      AggregateRef aggregate = info.getAggregate(ref);
      return aggregate != null ? aggregate.getDataType() : type;
   }

   // -------------------------------------------------------------------------
   // Variables
   // -------------------------------------------------------------------------

   private WorksheetModel.VariableModel readVariable(DefaultVariableAssembly dva, boolean primary) {
      AssetVariable var = dva.getVariable();

      if(var == null) {
         return new WorksheetModel.VariableModel(dva.getName(), null, null, null, null,
                                                 hidden(dva), primary);
      }

      String label = var.getAlias();
      String type = var.getTypeNode() != null ? var.getTypeNode().getType() : null;
      // AssetVariable extends UserVariable; getValueNode() holds the default value.
      XValueNode valueNode = var.getValueNode();
      Object rawDefault = valueNode != null ? valueNode.getValue() : null;
      // An expression default is stored as an ExpressionValue; its toString is "Expression[...]",
      // not the script the caller wrote.
      boolean expression = rawDefault instanceof ExpressionValue;
      String defaultValue = rawDefault == null ? null
         : expression ? ((ExpressionValue) rawDefault).getExpression() : rawDefault.toString();
      String defaultValueType = rawDefault == null ? null
         : expression ? WorksheetVariableDefault.EXPRESSION : WorksheetVariableDefault.VALUE;
      // A wiz-created variable with a type and no default carries a node holding no value, not
      // no node (UserVariable#setTypeNode creates one); the Composer reads both as None.
      Boolean none = rawDefault == null ? Boolean.TRUE : null;

      // The assembly name, not the inner variable's: they differ for the hidden copy backing a
      // mirror (OUTER..._n), and every write tool resolves the assembly name.
      return new WorksheetModel.VariableModel(dva.getName(), label, type, defaultValue,
                                              readVariableChoices(var), hidden(dva), primary,
                                              defaultValueType, none);
   }

   /**
    * Reads a variable's "Values" picker, matching the branching
    * {@code WorksheetMutationSupport.applyVariableChoices} writes: embedded ({@code getChoices()}
    * non-null) and query-mode ({@code getTableName()} non-null) are mutually exclusive, and
    * neither being set means no picker at all -- reported as {@code null}, not an empty/default
    * {@code ChoicesModel}.
    *
    * <p>{@code displayStyle == NONE} is checked FIRST, before {@code getChoices()}/
    * {@code getTableName()}, matching {@code VariableAssemblyDialogService} (the native Composer
    * variable dialog's own reader, {@code :101-104}). {@code applyVariableChoices} only clears
    * {@code choices}/{@code values}/{@code table} when a NEW {@code values}/{@code table} source
    * is supplied in the same call -- a caller that supplies only {@code displayStyle: "none"}
    * (turning the picker off without resupplying/clearing its source) leaves the old picker data
    * on the object untouched, which would otherwise read back as a fully populated picker
    * alongside a "none" style.
    */
   private WorksheetModel.ChoicesModel readVariableChoices(AssetVariable var) {
      if(var.getDisplayStyle() == UserVariable.NONE) {
         return null;
      }

      String displayStyle = WorksheetMutationSupport.displayStyleName(var.getDisplayStyle());

      if(var.getChoices() != null) {
         // getChoices()/getValues() are named from the write side's perspective
         // (UserVariable#setChoices/#setValues): "choices" holds the display labels, "values"
         // holds the underlying typed values -- see applyEmbeddedVariableChoices.
         return new WorksheetModel.ChoicesModel(stringify(var.getValues()),
                                                stringify(var.getChoices()), null, null, null,
                                                displayStyle);
      }

      if(var.getTableName() != null) {
         DataRef labelRef = var.getLabelAttribute();
         DataRef valueRef = var.getValueAttribute();
         return new WorksheetModel.ChoicesModel(null, null, var.getTableName(),
                                                labelRef != null ? labelRef.getAttribute() : null,
                                                valueRef != null ? valueRef.getAttribute() : null,
                                                displayStyle);
      }

      return null;
   }

   private static List<String> stringify(Object[] values) {
      List<String> result = new ArrayList<>(values.length);

      for(Object value : values) {
         result.add(value != null ? value.toString() : null);
      }

      return result;
   }

   // -------------------------------------------------------------------------
   // Named groups
   // -------------------------------------------------------------------------

   private WorksheetModel.NamedGroupModel readNamedGroup(DefaultNamedGroupAssembly nga,
                                                           boolean primary) {
      String name = nga.getName();

      DataRef attachedAttr = nga.getAttachedAttribute();
      SourceInfo attachedSource = nga.getAttachedSource();

      // COLUMN_ATTACHED covers two different, mutually exclusive attachment kinds that share the
      // same Java fields: a worksheet-table column (SourceInfo.ASSET, source = the worksheet
      // assembly's own name) versus a datasource/logical-model or physical-table path (any other
      // SourceInfo type). Reporting both under the same table/column fields would make a
      // datasource-scoped group indistinguishable from a worksheet-table-attached one, even though
      // no such worksheet table exists for it.
      String table = null;
      String column = null;
      String datasource = null;
      String logicalModel = null;
      String sourceTable = null;
      String attribute = null;
      String type = null;

      // The two attachment modes are exclusive: AttachedAssemblyImpl's setters never clear the
      // other mode's fields, so a stored group (e.g. one saved before retargeting cleared them)
      // can carry both. The attached type decides which side is reported.
      if(nga.getAttachedType() == AttachedAssembly.DATA_TYPE_ATTACHED) {
         type = nga.getAttachedDataType();
      }
      else if(attachedSource != null && attachedSource.getType() == SourceInfo.ASSET) {
         table = attachedSource.getSource();
         column = attachedAttr != null ? attachedAttr.getAttribute() : null;
      }
      else if(attachedSource != null) {
         datasource = attachedSource.getPrefix();

         if(attachedSource.getType() == SourceInfo.MODEL) {
            logicalModel = attachedSource.getSource();

            if(attachedAttr instanceof ColumnRef cr && cr.getDataRef() instanceof AttributeRef ar) {
               sourceTable = ar.getEntity();
               attribute = ar.getAttribute();
            }
         }
         else {
            sourceTable = attachedSource.getSource();
            attribute = attachedAttr != null ? attachedAttr.getAttribute() : null;
         }
      }

      NamedGroupInfo ngi = nga.getNamedGroupInfo();
      boolean groupOthers = ngi != null && ngi.getOthers() == XConstants.GROUP_OTHERS;

      List<WorksheetModel.GroupMappingModel> mappings = new ArrayList<>();

      if(ngi != null) {
         String[] groups = ngi.getGroups(false);

         for(String group : groups) {
            ConditionList conds = ngi.getGroupCondition(group);
            List<String> values = new ArrayList<>();
            String operation = null;

            if(conds != null) {
               int size = conds.getConditionSize();

               for(int i = 0; i < size; i++) {
                  if(!conds.isConditionItem(i)) {
                     continue;
                  }

                  ConditionItem item = conds.getConditionItem(i);

                  if(item == null) {
                     continue;
                  }

                  XCondition xc = item.getXCondition();

                  // Bug #78394: a DATE_IN group's DateCondition is a sibling of Condition, so it
                  // read back as values:[] with no operation and could not be edited from its
                  // readback. add_named_group never negates one; a negated one has no operation
                  // string, as in groupMappingOperation.
                  if(xc instanceof DateCondition dc) {
                     if(operation == null && !dc.isNegated()) {
                        operation = "DATE_IN";
                     }

                     if(dc.getName() != null) {
                        values.add(dc.getName());
                     }
                  }
                  else if(xc instanceof Condition c) {
                     if(operation == null) {
                        operation = groupMappingOperation(c);
                     }

                     for(int v = 0; v < c.getValueCount(); v++) {
                        Object val = c.getValue(v);
                        values.add(val != null ? val.toString() : null);
                     }
                  }
               }
            }

            mappings.add(new WorksheetModel.GroupMappingModel(group, values, operation));
         }
      }

      return new WorksheetModel.NamedGroupModel(
         name, table, column, datasource, logicalModel, sourceTable, attribute, type, mappings,
         groupOthers, hidden(nga), primary);
   }

   /**
    * The inverse of {@link WorksheetMutationSupport#parseOperation}/{@code isNegatedOperation}/
    * {@code isEqualInclusive} — recovers the {@code operation} string {@code add_named_group}
    * would need to recreate this exact condition, so a group read back and then edited doesn't
    * silently lose e.g. a {@code STARTING_WITH} match down to plain equality. Returns {@code null}
    * (omitted on the wire) for an operation this vocabulary cannot express.
    */
   private String groupMappingOperation(Condition c) {
      boolean negated = c.isNegated();

      // Only EQUAL_TO/ONE_OF/NULL have a negated string in this vocabulary ("!=", "NOT_ONE_OF",
      // "NOT_NULL"); the rest have no "NOT_..." counterpart add_named_group accepts. A negated
      // LESS_THAN/GREATER_THAN/BETWEEN/STARTING_WITH/CONTAINS/LIKE is reachable here even though
      // this tool never creates one -- a human can build one via the Composer's general condition
      // editor (Condition.isNegatedChangeable() is unconditionally true) -- so reporting the
      // positive string for a negated condition would silently flip its meaning if fed back into
      // add_named_group/edit_named_group. Returning null (per this method's own contract) is
      // correct there: it says "can't be expressed", not "not negated".
      return switch(c.getOperation()) {
         case XCondition.EQUAL_TO -> negated ? "NOT_EQUAL_TO" : "EQUAL_TO";
         case XCondition.LESS_THAN -> negated ? null : c.isEqual() ? "LESS_THAN_OR_EQUAL" : "LESS_THAN";
         case XCondition.GREATER_THAN -> negated ? null : c.isEqual() ? "GREATER_THAN_OR_EQUAL" : "GREATER_THAN";
         case XCondition.BETWEEN -> negated ? null : "BETWEEN";
         case XCondition.ONE_OF -> negated ? "NOT_ONE_OF" : "ONE_OF";
         case XCondition.STARTING_WITH -> negated ? null : "STARTING_WITH";
         case XCondition.CONTAINS -> negated ? null : "CONTAINS";
         case XCondition.LIKE -> negated ? null : "LIKE";
         case XCondition.NULL -> negated ? "NOT_NULL" : "NULL";
         default -> null;
      };
   }

   // -------------------------------------------------------------------------
   // Joins
   // -------------------------------------------------------------------------

   private List<WorksheetModel.JoinModel> readJoins(TableAssembly t) {
      if(!(t instanceof AbstractJoinTableAssembly joinTable)) {
         return Collections.emptyList();
      }

      Enumeration<TableAssemblyOperator> operators = joinTable.getOperators();

      if(operators == null) {
         return Collections.emptyList();
      }

      String[] tnames = joinTable.getTableNames();
      // Only safe when there are exactly 2 source tables: with 2 tables there is exactly one
      // possible (ltable, rtable) pair, so this cannot mismatch a non-adjacent edge the way a
      // positional guess could for 3+ table joins/merges (see bug-76788-WBS-067's refutation) --
      // not even across a later "reorder subtables" action.
      boolean canFallbackByPosition = tnames != null && tnames.length == 2;

      List<WorksheetModel.JoinModel> joins = new ArrayList<>();

      while(operators.hasMoreElements()) {
         TableAssemblyOperator operator = operators.nextElement();

         if(operator == null) {
            continue;
         }

         for(TableAssemblyOperator.Operator op : operator.getOperators()) {
            if(op == null) {
               continue;
            }

            String leftTable = op.getLeftTable();
            String rightTable = op.getRightTable();

            // Tightened per refutation recheck: only fall back when BOTH fields are null --
            // every producer actually seen (MergeJoinService/CrossJoinService) always nulls
            // them together, so this avoids ever clobbering an already-valid field from some
            // future producer that leaves only one side null.
            if(leftTable == null && rightTable == null && canFallbackByPosition) {
               leftTable = tnames[0];
               rightTable = tnames[1];
            }

            if(leftTable == null || rightTable == null) {
               continue;
            }

            String leftKey = op.getLeftAttribute() != null
               ? outputName(op.getLeftAttribute()) : null;
            String rightKey = op.getRightAttribute() != null
               ? outputName(op.getRightAttribute()) : null;
            String opName = op.getName();

            joins.add(new WorksheetModel.JoinModel(leftTable, leftKey, rightTable, rightKey, opName));
         }
      }

      return joins;
   }

   // -------------------------------------------------------------------------
   // Filters / conditions
   // -------------------------------------------------------------------------

   private List<WorksheetModel.FilterModel> readConditions(ConditionListWrapper wrapper) {
      return readConditions(wrapper, null);
   }

   private List<WorksheetModel.FilterModel> readConditions(ConditionListWrapper wrapper,
                                                           AggregateInfo aggregateInfo)
   {
      if(wrapper == null || wrapper.isEmpty()) {
         return Collections.emptyList();
      }

      List<WorksheetModel.FilterModel> result = new ArrayList<>();
      int size = wrapper.getConditionSize();
      String pendingJunction = null;
      // Bug #77003 (WSC-006): the PRECEDING junction's own level (WorksheetMutationSupport.
      // JunctionSpec.level on the write side) -- a condition list always alternates condition/
      // junction/condition/... nodes, so this plus the condition item's own level (below) is
      // enough to reconstruct the exact write-side ConditionNode sequence; see FilterModel's
      // own javadoc for the worked (A=1 OR A=7) AND B=2 vs. A=1 OR (A=7 AND B=2) example.
      Integer pendingJunctionLevel = null;

      for(int i = 0; i < size; i++) {
         if(wrapper.isJunctionOperator(i)) {
            JunctionOperator jop = wrapper.getJunctionOperator(i);
            pendingJunction = jop.getJunction() == JunctionOperator.AND ? "AND" : "OR";
            pendingJunctionLevel = jop.getLevel();
         }
         else if(wrapper.isConditionItem(i)) {
            ConditionItem item = wrapper.getConditionItem(i);

            if(item == null) {
               continue;
            }

            DataRef dataRef = item.getAttribute();
            XCondition xc = item.getXCondition();
            // A pre/post filter's aggregate/group ref keeps the source column: remove_filter
            // (resolveRemoveFilterField in worksheetTools.ts, backed by WorksheetMutationSupport.
            // removeFilter server-side) matches it against the aggregate's source column. A ranking
            // condition's own field is never scanned by remove_filter (it comes from a separate
            // rankingConditionList, not pre/postConditionList), so it reports the alias instead,
            // consistent with aggregates.groups[].field so set_ranking/set_rankings round-trips the
            // read-back field (Bug #80039).
            String field = dataRef == null ? null
               : xc instanceof RankingCondition ? outputName(dataRef)
               : (dataRef instanceof AggregateRef || dataRef instanceof GroupRef)
               ? dataRef.getAttribute() : outputName(dataRef);
            String operation = xc != null ? operationName(xc) : null;
            List<String> values = extractValues(xc);
            String choiceQuery = extractChoiceQuery(xc);
            List<WorksheetModel.ValueSpecModel> valueSpecs = extractValueSpecs(xc);
            // Bug #77003 (WSC-005): reported for EVERY operator, not just the three
            // (=/ONE_OF/NULL) whose negation operationName() already encodes into the
            // operator string itself -- see FilterModel's own javadoc.
            boolean negated = xc != null && xc.isNegated();

            result.add(new WorksheetModel.FilterModel(
               field, operation, values, pendingJunction, choiceQuery, valueSpecs, negated,
               item.getLevel(), pendingJunctionLevel,
               xc instanceof RankingCondition rc ? rankingOf(rc.getDataRef(), aggregateInfo)
                  : null));
            pendingJunction = null;
            pendingJunctionLevel = null;
         }
      }

      return result;
   }

   /**
    * The spelling of a ranking condition's {@code of} reference that set_ranking/set_rankings
    * accept back: the aggregate's alias, else its source column. When several aggregates of
    * {@code info} share that name the name alone cannot say which one is meant, so the view form
    * (e.g. {@code Average(Qty)}) is returned instead. Null when the ranking has no {@code of}.
    */
   public static String rankingOf(DataRef ref, AggregateInfo info) {
      if(ref == null) {
         return null;
      }

      String name = outputName(ref);

      if(ref instanceof AggregateRef ar && info != null) {
         int same = 0;

         for(AggregateRef other : info.getAggregates()) {
            if(Objects.equals(outputName(other), name)) {
               same++;
            }
         }

         if(same > 1) {
            return ar.toView();
         }
      }

      return name;
   }

   private static String outputName(DataRef ref) {
      DataRef inner = ref;

      if(ref instanceof AggregateRef || ref instanceof GroupRef) {
         inner = ((ref instanceof AggregateRef ar) ? ar.getDataRef() : ((GroupRef) ref).getDataRef());
      }

      if(inner instanceof ColumnRef cr && cr.getAlias() != null && !cr.getAlias().isBlank()) {
         return cr.getAlias();
      }

      return ref.getAttribute();
   }

   /**
    * Converts an {@link XCondition} operation integer + negated/equal flags to the
    * human-readable string that {@code WorksheetMutationSupport.parseOperation()} accepts.
    * This keeps the read-model round-trippable: an agent can read a condition and
    * reproduce or edit it using exactly the string it received.
    */
   private static String operationName(XCondition xc) {
      boolean negated = xc.isNegated();
      boolean equal   = xc.isEqual();
      return switch(xc.getOperation()) {
         case XCondition.EQUAL_TO      -> negated ? "!=" : "=";
         case XCondition.LESS_THAN     -> equal ? "<=" : "<";
         case XCondition.GREATER_THAN  -> equal ? ">=" : ">";
         case XCondition.BETWEEN       -> "BETWEEN";
         case XCondition.ONE_OF        -> negated ? "NOT_ONE_OF" : "ONE_OF";
         case XCondition.STARTING_WITH -> "STARTING_WITH";
         case XCondition.CONTAINS      -> "CONTAINS";
         case XCondition.LIKE          -> "LIKE";
         case XCondition.NULL          -> negated ? "NOT_NULL" : "NULL";
         case XCondition.DATE_IN       -> "DATE_IN";
         case XCondition.TOP_N         -> "TOP_N";
         case XCondition.BOTTOM_N      -> "BOTTOM_N";
         default                       -> String.valueOf(xc.getOperation());
      };
   }

   private List<String> extractValues(XCondition xc) {
      if(xc instanceof RankingCondition rc) {
         // RankingCondition.getN() carries the ranking's row count, which -- since Bug #75950
         // -- can itself be a "$(variableName)" reference (a raw String, or a UserVariable if
         // this condition round-tripped through XML). Surfacing it here, the same way a filter
         // condition's values are surfaced, is what lets rename_variable/delete_variable's
         // findVariableReferences scan (stylebi-wiz's worksheetTools.ts) actually see it --
         // without this, that scan finds every $(name) EXCEPT one used only as a ranking count,
         // and rename/delete reports no dangling references while leaving a live one behind.
         Object n = rc.getN();

         if(n == null) {
            return Collections.emptyList();
         }

         return Collections.singletonList(
            n instanceof UserVariable uvar ? "$(" + uvar.getName() + ")" : n.toString());
      }

      if(xc instanceof DateCondition dc) {
         // DATE_IN's value is a named range (e.g. "Last quarter"), not a literal in
         // getValue()/getValueCount() -- DateCondition is a sibling of Condition, not a
         // subtype (both extend AbstractCondition directly), so it never reaches the
         // instanceof Condition branch below and always fell through to []. getName() is
         // exactly the range name addFilter/resolveDateInCondition resolved this condition
         // from, so surfacing it here is what makes the read round-trippable.
         String name = dc.getName();
         return name != null ? Collections.singletonList(name) : Collections.emptyList();
      }

      if(!(xc instanceof Condition c)) {
         return Collections.emptyList();
      }

      int count = c.getValueCount();
      List<String> values = new ArrayList<>(count);

      for(int i = 0; i < count; i++) {
         Object v = c.getValue(i);
         values.add(v != null ? v.toString() : null);
      }

      return values;
   }

   /**
    * Finds the browse-query marker ({@code "table]:[column"}) that {@code set_conditions}/
    * {@code edit_condition} may have set on a {@code $(name)} variable value, by scanning a
    * plain {@link Condition}'s values for the first {@link UserVariable} with a non-blank
    * {@code choiceQuery}. Not applicable to {@code RankingCondition} (its {@code n} is a row
    * count, not a browse-query-eligible picker value) or {@code DateCondition} (no variable
    * values), so both fall through the {@code instanceof Condition} check and return null.
    */
   private String extractChoiceQuery(XCondition xc) {
      if(!(xc instanceof Condition c)) {
         return null;
      }

      for(int i = 0; i < c.getValueCount(); i++) {
         Object v = c.getValue(i);

         if(v instanceof UserVariable uv && uv.getChoiceQuery() != null &&
            !uv.getChoiceQuery().isBlank())
         {
            return uv.getChoiceQuery();
         }
      }

      return null;
   }

   /**
    * Recovers the field-reference/expression values {@link #extractValues} collapses to a bare,
    * indistinguishable string via {@code Object.toString()} (Bug #76922) -- scans a plain
    * {@link Condition}'s values for a {@link DataRef} (field reference, from a
    * {@code valueSpecs} {@code "field"} entry, or a native-UI field-vs-field condition value)
    * or an {@link ExpressionValue} (from a {@code valueSpecs} {@code "expression"} entry, or a
    * native-UI expression condition value), and reports each one's real identity plus its
    * position in {@code values} -- so a caller can tell it apart from an ordinary literal (a
    * {@code $(name)} variable is already distinguishable via its own "$(" convention and is not
    * reported here). Returns {@code null} (never an empty list) when the condition has none, so
    * an ordinary literal-only condition's JSON is unaffected -- matching
    * {@link #extractChoiceQuery}'s own null-for-absent convention. Not applicable to
    * {@code RankingCondition}/{@code DateCondition}, same reasoning as
    * {@link #extractChoiceQuery}. A {@link SubQueryValue} (set_conditions writes it from a
    * {@code "subquery"} valueSpec) is reported as a {@code "subquery"} entry naming its table,
    * column and correlation, so a caller can tell it apart from the {@code "Query[name]"} text
    * in {@code values}.
    */
   private List<WorksheetModel.ValueSpecModel> extractValueSpecs(XCondition xc) {
      if(!(xc instanceof Condition c)) {
         return null;
      }

      List<WorksheetModel.ValueSpecModel> specs = null;

      for(int i = 0; i < c.getValueCount(); i++) {
         Object v = c.getValue(i);

         if(v instanceof ExpressionValue ev) {
            if(specs == null) {
               specs = new ArrayList<>();
            }

            // ExpressionValue.getType() renders "Javascript"/"SQL" (its own constants); the
            // write side's ConditionValueSpec.expressionType contract is lower-case "js"/"sql"
            // -- map back to that token for symmetry, so a value read back here round-trips
            // straight into a new set_conditions/set_post_conditions/set_mv_conditions call.
            String expressionType = ExpressionValue.JAVASCRIPT.equals(ev.getType()) ? "js" : "sql";
            specs.add(new WorksheetModel.ValueSpecModel(
               i, "expression", null, ev.getExpression(), expressionType));
         }
         else if(v instanceof DataRef ref) {
            if(specs == null) {
               specs = new ArrayList<>();
            }

            specs.add(new WorksheetModel.ValueSpecModel(i, "field", ref.getName(), null, null));
         }
         else if(v instanceof SubQueryValue sq) {
            if(specs == null) {
               specs = new ArrayList<>();
            }

            WorksheetModel.SubQueryWhereModel where = sq.getSubAttribute() == null ? null :
               new WorksheetModel.SubQueryWhereModel(
                  sq.getSubAttribute().getName(),
                  sq.getMainAttribute() == null ? null : sq.getMainAttribute().getName());
            specs.add(new WorksheetModel.ValueSpecModel(
               i, "subquery", null, null, null, sq.getQuery(),
               sq.getAttribute() == null ? null : sq.getAttribute().getName(), where));
         }
      }

      return specs;
   }

   // -------------------------------------------------------------------------
   // Aggregates
   // -------------------------------------------------------------------------

   private WorksheetModel.AggregateModel readAggregates(TableAssembly t) {
      AggregateInfo info = t.getAggregateInfo();

      if(info == null || info.isEmpty()) {
         return null;
      }

      // Groups
      GroupRef[] groupRefs = info.getGroups();
      List<WorksheetModel.AggregateModel.GroupModel> groups = new ArrayList<>(groupRefs.length);

      for(GroupRef gr : groupRefs) {
         String dateLevel = WorksheetEditService.Editor.dateOptionName(gr.getDateGroup());

         // set_group_aggregate materializes a date-level group as a DateRangeRef-wrapped
         // column (see WorksheetMutationSupport#applyAggregateInfo) — gr.getName() on that
         // would return the internal bucketing name (e.g. "Quarter(orderDate)"), not the
         // field the caller originally asked to group by. Report the wrapped base column's
         // name instead so the round trip is faithful to what set_group_aggregate accepted.
         DataRef base = gr.getDataRef();
         String field =
            base instanceof ColumnRef cr && cr.getDataRef() instanceof DateRangeRef dr
               ? dr.getDataRef().getName() : gr.getName();
         groups.add(new WorksheetModel.AggregateModel.GroupModel(
            field, dateLevel, gr.isTimeSeries(), gr.getNamedGroupAssembly(), gr.getName()));
      }

      // Aggregates (primary + secondary)
      AggregateRef[] aggRefs = info.getAggregates();
      AggregateRef[] secondaryRefs = info.getSecondaryAggregates();
      List<WorksheetModel.AggregateModel.AggregateRefModel> aggregates =
         new ArrayList<>(aggRefs.length + secondaryRefs.length);

      for(AggregateRef ar : aggRefs) {
         aggregates.add(readAggregateRef(ar));
      }

      for(AggregateRef ar : secondaryRefs) {
         aggregates.add(readAggregateRef(ar));
      }

      return new WorksheetModel.AggregateModel(groups, aggregates, info.isCrosstab());
   }

   private WorksheetModel.AggregateModel.AggregateRefModel readAggregateRef(AggregateRef ar) {
      String column = ar.getAttribute();
      AggregateFormula formula = ar.getFormula();
      String formulaName = formula != null ? formula.getName() : null;
      String alias = null;

      if(ar.getDataRef() instanceof ColumnRef cr) {
         alias = cr.getAlias();
      }

      Integer n = formula != null && formula.hasN() ? ar.getN() : null;

      String percentageOf = switch(ar.getPercentageOption()) {
         case XConstants.PERCENTAGE_OF_GROUP -> "group";
         case XConstants.PERCENTAGE_OF_GRANDTOTAL -> "grand_total";
         default -> null;
      };

      DataRef secondary = ar.getSecondaryColumn();
      String secondaryColumn = secondary != null ? secondary.getAttribute() : null;

      return new WorksheetModel.AggregateModel.AggregateRefModel(column, formulaName, alias, n,
                                                                 percentageOf, secondaryColumn);
   }

   // -------------------------------------------------------------------------
   // Sorts
   // -------------------------------------------------------------------------

   private List<WorksheetModel.SortModel> readSorts(TableAssembly t) {
      SortInfo sortInfo = t.getSortInfo();

      if(sortInfo == null || sortInfo.getSortCount() == 0) {
         return Collections.emptyList();
      }

      SortRef[] sortRefs = sortInfo.getSorts();
      List<WorksheetModel.SortModel> sorts = new ArrayList<>(sortRefs.length);

      for(SortRef sr : sortRefs) {
         DataRef sortRef = sr.getDataRef();
         String field = sortRef != null ? outputName(sortRef) : sr.getAttribute();
         String order = sr.getOrder() == XConstants.SORT_ASC ? "ASC" : "DESC";
         sorts.add(new WorksheetModel.SortModel(field, order));
      }

      return sorts;
   }
}
