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
package inetsoft.web.wiz.worksheet.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Read-model DTO representing a worksheet's structure as seen by the agent.
 *
 * <p>All fields are plain Java records — no Spring / JPA dependencies — so the
 * class can be constructed anywhere (tests, service, controller) without a
 * container.</p>
 *
 * <p>Every record here omits its null fields, matching the sibling DTOs under
 * {@code inetsoft.web.wiz.model}. This payload is read by an LLM, and a field that is absent says
 * exactly what a field that is {@code null} says while costing nothing —
 * {@code "concatType": null, "concatCompatible": null, "autoUpdate": null} on every plain table
 * adds up. {@code NON_NULL} and deliberately not {@code NON_EMPTY}: an empty {@code sources} or
 * {@code joins} list is a meaningful answer ("built on nothing", "no predicates") and must stay on
 * the wire.</p>
 *
 * <p>Any assembly kind can be the worksheet's primary assembly. Tables, variables, named groups
 * and mirrors each carry an always-emitted {@code primary} flag; {@code primaryAssembly} names the
 * primary assembly of any kind, including a kind not listed here (a condition or date range that
 * is not a mirror), and is omitted when the worksheet has no primary assembly.</p>
 *
 * @param primaryAssembly name of the worksheet's primary assembly, whatever its kind
 * @param maxColumns      the organization's column limit: the number of visible columns a
 *                        table shows when it is previewed or viewed as live data, whatever
 *                        its own width. A table can be built, and read back by this model,
 *                        with more columns than that and nothing in the table says so, so a
 *                        reader compares a table's visible columns against this value.
 *                        Always present on a server that has the field; absent from an
 *                        older server's answer
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WorksheetModel(List<TableModel> tables, List<VariableModel> variables,
                             List<NamedGroupModel> namedGroups, List<MirrorModel> mirrors,
                             String primaryAssembly, Integer maxColumns) {

   /**
    * A non-table mirror assembly -- a variable, named group, condition or date range mirrored from
    * another worksheet. A table mirror is a table and is listed in {@code tables} instead (type
    * {@code "MIRROR"}). Mirrors of these kinds have no definition of their own: it lives in the
    * source worksheet, so they cannot be edited here and are removed with {@code delete_table}.
    *
    * <p>Adding one also creates hidden copies of the source's assemblies inside this worksheet;
    * those carry {@code hidden: true} in {@code variables}/{@code namedGroups}/{@code tables} and
    * are owned by the mirror.</p>
    *
    * @param name        the mirror's assembly name
    * @param kind        {@code "variable"}, {@code "named group"}, {@code "condition"} or
    *                    {@code "date range"}
    * @param source      the source worksheet path for an outer mirror, otherwise the name of the
    *                    mirrored assembly in this worksheet; {@code null} when unknown
    * @param sourceScope {@code "global"} or {@code "user"}: the repository scope of the source
    *                    worksheet for an outer mirror (the same path can exist in both scopes);
    *                    omitted when the source is in this worksheet
    * @param outerMirror whether the source is another worksheet
    * @param autoUpdate  whether the mirror follows its source automatically
    * @param primary     {@code true} if this is the worksheet's primary assembly; always emitted
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record MirrorModel(String name, String kind, String source, String sourceScope,
                             boolean outerMirror, boolean autoUpdate, boolean primary) {}

   /**
    * The saved worksheet a visible cross-worksheet table mirror was copied from. This locates a
    * worksheet, not an assembly: a mirror made by {@code add_mirror(path)} or by dropping a
    * worksheet on the canvas always mirrors that worksheet's primary table.
    *
    * @param path  the source worksheet's repository path
    * @param scope {@code "global"} or {@code "user"}; the same path can exist in both
    * @param owner the owning user, for {@code "user"} scope only; omitted otherwise
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record MirrorOf(String path, String scope, String owner) {}

   /**
    * A single table assembly inside the worksheet.
    *
    * @param name               assembly name
    * @param type               one of {@code "EMBEDDED"}, {@code "EMBEDDED_SNAPSHOT"},
    *                           {@code "JOIN"}, {@code "CONCAT"}, {@code "MIRROR"},
    *                           {@code "UNPIVOT"}, {@code "ROTATED"}, {@code "TABLE"}.
    *                           {@code "EMBEDDED_SNAPSHOT"} is a table imported through the
    *                           Composer's file-import wizard: its data is read-only, and
    *                           {@code edit_cell}/{@code insert_row}/{@code delete_row} refuse it
    * @param columns            the table's columns, hidden ones included — see
    *                           {@link ColumnModel#visible()}
    * @param joins              join predicates; non-null, empty for non-join tables
    * @param sources            the assemblies this one is built from, <b>in order</b>; empty for a
    *                           table with no sources. Order carries meaning: for a
    *                           {@code CONCAT} the first entry supplies the whole column list (see
    *                           {@code ConcatenatedTableAssembly.getDefaultColumnSelection}) and,
    *                           for a MINUS, decides which table is subtracted from which. Without
    *                           this an agent cannot tell which tables a concatenation combines,
    *                           cannot supply the full subtable list that reordering requires, and
    *                           cannot tell that editing a table will reshape a concatenation
    *                           downstream. A cross or merge join also reports its sources here,
    *                           since those carry no join predicates and so leave {@code joins}
    *                           empty — an empty {@code joins} means "no predicates", never "no
    *                           sources". A {@code MIRROR}, {@code ROTATED} or {@code UNPIVOT}
    *                           reports the single table it is built on.
    * @param concatType         {@code "UNION"}, {@code "INTERSECT"} or {@code "MINUS"} for a
    *                           {@code CONCAT}; {@code null} otherwise. A concatenation carries one
    *                           operation per adjacent pair of {@code sources} and they need not
    *                           agree, so {@code "MIXED"} is reported when they differ (the
    *                           per-pair operations are not exposed).
    * @param concatDistinct     for a {@code CONCAT}, whether its pairs de-duplicate rows
    *                           ({@code UNION} vs. {@code UNION ALL}); {@code null} otherwise, or
    *                           when its pairs disagree. Unlike {@code concatType} there is no
    *                           {@code "MIXED"} sentinel — {@code Boolean} has no three-state slot —
    *                           so disagreement reads the same as "not present".
    * @param concatCompatible   for a {@code CONCAT}, whether its sources line up by type as well as
    *                           by count; {@code null} otherwise. Sources are combined by position,
    *                           so a pair that lines up numerically but not by type produces a
    *                           column carrying two unrelated kinds of value. {@code false} is what
    *                           Composer draws as a warning on the connection, and it is the only
    *                           way to see the problem in a concatenation the agent did not build —
    *                           {@code add_concatenation} refuses to create one.
    * @param autoUpdate         a mirror's <b>effective</b> auto-update flag; {@code null} for
    *                           anything that is not a mirror. Effective, not stored: a mirror whose
    *                           source is in the same worksheet always reports {@code true} however
    *                           the flag was set, since {@code MirrorAssemblyImpl} answers
    *                           {@code auto || !isOuterMirror()}.
    * @param preConditions      pre-aggregate filter conditions
    * @param postConditions     post-aggregate filter conditions
    * @param rankingConditions  ranking / top-N conditions
    * @param mvUpdatePreConditions  pre-aggregate MV update (append) conditions; empty when none
    * @param mvUpdatePostConditions post-aggregate MV update (append) conditions; empty when none
    * @param mvDeletePreConditions  pre-aggregate MV delete conditions; empty when none
    * @param mvDeletePostConditions post-aggregate MV delete conditions; empty when none
    * @param mvForceAppendUpdates   whether an MV update's results are always appended to
    *                               existing data
    * @param aggregates         group-by / aggregate info; {@code null} when none is set
    * @param sorts              sort directives; empty when none
    * @param primary            {@code true} if this is the worksheet's primary assembly
    * @param description        the table's own description; {@code null} when unset
    * @param maxRows            the row limit in effect, or {@code null} when there is none. This
    *                           is the <em>effective</em> limit, not the stored one: the assembly
    *                           folds {@code query.runtime.maxrow} and the organization row limit
    *                           into it, so on a capped server this can be smaller than the number
    *                           written, and a table stored as unlimited reports the cap. It is the
    *                           same value the Composer's table-properties dialog shows. Anything
    *                           {@code <= 0} is no limit at all — the engine applies one only when
    *                           it is positive — and all of those report {@code null}, so {@code 0}
    *                           is not a limit of zero rows.
    * @param distinct           whether the table returns only distinct rows
    * @param mergeable          whether the table's query is merged into a single SQL statement —
    *                           the Composer's own table-properties dialog "Mergeable" checkbox
    * @param visibleInViewsheet whether the table is exposed to viewsheets bound to this sheet
    * @param mode               the table's display mode — {@code live}, {@code full},
    *                           {@code detail} or {@code edit} — derived from the same three flags
    *                           {@code set_table_mode} writes, since no single field stores it.
    *                           {@code set_table_mode} also accepts {@code default}, which is not
    *                           a state of its own and so never appears here: the writer resolves
    *                           it to live for an embedded table and metadata for a bound one, and
    *                           it reads back as {@code detail} or {@code full} accordingly
    * @param x                  the assembly's horizontal pixel offset on the worksheet canvas;
    *                           {@code null} only if the assembly carries no offset at all
    * @param y                  the assembly's vertical pixel offset on the worksheet canvas;
    *                           {@code null} only if the assembly carries no offset at all
    * @param referencedVariables the worksheet variables this table's SQL or conditions reference
    *                           (declared and undeclared alike), by name; empty when it references
    *                           none. For a SQL-bound table this resolves the actual name-placeholder
    *                           tokens in its query; for any other table type it reflects whatever
    *                           its own filter/ranking/TopN conditions reference, recursively
    *                           aggregated across upstream sources for a join, concat or mirror table
    * @param hidden             {@code true} for a hidden copy that backs a mirror (see
    *                           {@link MirrorModel}); {@code null} otherwise. Such a copy is not
    *                           user content: it cannot be edited, renamed or deleted directly
    * @param mirrorOf           for a visible table mirror copied from another saved worksheet, the
    *                           worksheet it was copied from (path, scope, and owner for user
    *                           scope); {@code null} for every other table, including a mirror of
    *                           a table in this same worksheet and a mirror's hidden copies. It
    *                           locates a worksheet, not an assembly: such a mirror always mirrors
    *                           the source worksheet's primary table
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record TableModel(
      String name,
      String type,
      List<ColumnModel> columns,
      List<JoinModel> joins,
      List<String> sources,
      String concatType,
      Boolean concatDistinct,
      Boolean concatCompatible,
      Boolean autoUpdate,
      List<FilterModel> preConditions,
      List<FilterModel> postConditions,
      List<FilterModel> rankingConditions,
      AggregateModel aggregates,
      List<SortModel> sorts,
      boolean primary,
      String description,
      Integer maxRows,
      boolean distinct,
      boolean mergeable,
      boolean visibleInViewsheet,
      String mode,
      Integer x,
      Integer y,
      List<String> referencedVariables,
      List<FilterModel> mvUpdatePreConditions,
      List<FilterModel> mvUpdatePostConditions,
      List<FilterModel> mvDeletePreConditions,
      List<FilterModel> mvDeletePostConditions,
      boolean mvForceAppendUpdates,
      Boolean hidden,
      MirrorOf mirrorOf
   ) {}

   /**
    * A single column in a table.
    *
    * <p>Hidden columns are included: the list is read from the private column selection, not the
    * public one, which is why {@code visible} is needed to tell them apart.</p>
    *
    * @param name        attribute (column) name
    * @param type        XSchema data-type string (e.g. {@code "string"}, {@code "integer"})
    * @param alias       display alias; may be {@code null} or empty
    * @param expression  script expression when the column is an expression column;
    *                    {@code null} for plain attribute columns
    * @param description user-defined column description; may be {@code null}
    * @param visible     {@code false} once a column is hidden. A hidden column stays in this list
    *                    but drops out of the assembly's data, and is excluded from the public
    *                    column selection that a concatenation counts when it checks its sources
    *                    match — so anything comparing column counts has to filter on this rather
    *                    than take the list length, and anything comparing the model against real
    *                    rows has to expect hidden columns to be missing from the data.
    * @param rangeOptions the Numeric Range dialog's checkboxes, for a numeric range column only;
    *                     {@code null} (absent from the JSON) for every other column
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record ColumnModel(String name, String type, String alias, String expression,
                             String description, boolean visible, RangeOptionsModel rangeOptions)
   {
      public ColumnModel(String name, String type, String alias, String expression,
                         String description, boolean visible)
      {
         this(name, type, alias, expression, description, visible, null);
      }
   }

   /**
    * A numeric range column's bucket options, as {@code add_numeric_range_column}/
    * {@code edit_numeric_range_column} take them.
    *
    * @param lessThanMin    the "Less Than Min" bucket (below the first boundary) is shown
    * @param greaterThanMax the "Greater Than Max" bucket (above the last boundary) is shown
    * @param upperInclusive {@code true} when buckets include their upper bound
    *                       ({@code InclusiveType.UPPER}); {@code false} for lower-inclusive
    * @param inclusiveType  the raw {@code InclusiveType} name, present only for {@code "NONE"}
    *                       (reachable from a saved file, never from the Composer dialog or these
    *                       tools), where {@code upperInclusive == false} would otherwise be read
    *                       as lower-inclusive
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record RangeOptionsModel(boolean lessThanMin, boolean greaterThanMax,
                                   boolean upperInclusive, String inclusiveType) {}

   /**
    * A join predicate between two tables.
    *
    * @param leftTable  name of the left-hand table assembly
    * @param leftKey    attribute name from the left table
    * @param rightTable name of the right-hand table assembly
    * @param rightKey   attribute name from the right table
    * @param op         join operator name (e.g. {@code "INNER_JOIN"}, {@code "LEFT_JOIN"})
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record JoinModel(
      String leftTable,
      String leftKey,
      String rightTable,
      String rightKey,
      String op
   ) {}

   /**
    * One non-literal value inside a {@link FilterModel}'s {@code values} list -- a comparison
    * against another column ({@code "field"}) or a computed expression ({@code "expression"}),
    * mirroring {@code WorksheetMutationSupport.ConditionValueSpec} field-for-field so a value
    * read back here can be fed straight into {@code set_conditions}/{@code set_post_conditions}/
    * {@code set_mv_conditions}'s own {@code valueSpecs} without reshaping (Bug #76922). Not
    * accepted by {@code edit_condition}/{@code add_filter} -- those two tools have no
    * {@code valueSpecs} parameter at all.
    *
    * @param index          0-based position of this value within the condition's own
    *                       {@code values} list -- {@code values.get(index)} is this SAME
    *                       value's pre-existing, lossy plain-string fallback (e.g.
    *                       {@code "MixedValuesProbe.B"} for a field reference), left there
    *                       unchanged for backward compatibility.
    * @param valueType      {@code "field"}, {@code "expression"} or {@code "subquery"}. A
    *                       {@code "subquery"} entry is written back by the condition-tree
    *                       tools, not by add_filter/edit_condition.
    * @param field          the referenced column's qualified name (or bare alias, when the
    *                       column has a display alias); set only when valueType is
    *                       {@code "field"}
    * @param expression     the expression body; set only when valueType is {@code "expression"}
    * @param expressionType {@code "sql"} or {@code "js"}; set only when valueType is
    *                       {@code "expression"}
    * @param subQueryName   the worksheet table the sub query reads from; set only when
    *                       valueType is {@code "subquery"}
    * @param inSubQueryColumn the column of that table whose value is the operand; set only
    *                       when valueType is {@code "subquery"}
    * @param where          the per-row correlation of a correlated sub query; {@code null}
    *                       for an uncorrelated one
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record ValueSpecModel(int index, String valueType, String field,
                                 String expression, String expressionType,
                                 String subQueryName, String inSubQueryColumn,
                                 SubQueryWhereModel where) {
      public ValueSpecModel(int index, String valueType, String field, String expression,
                            String expressionType)
      {
         this(index, valueType, field, expression, expressionType, null, null, null);
      }
   }

   /**
    * The correlation of a {@code "subquery"} {@link ValueSpecModel}, in the vocabulary of
    * {@code WorksheetTable.SubQueryWhere}.
    *
    * @param subQueryColumn     the sub query table's column matched per row
    * @param currentTableColumn the current table's column it is matched against
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record SubQueryWhereModel(String subQueryColumn, String currentTableColumn) {}

   /**
    * A single filter condition item.
    *
    * @param field     attribute name the condition applies to
    * @param operation human-readable operator string — one of {@code "="}, {@code "!="},
    *                  {@code "<"}, {@code "<="}, {@code ">"}, {@code ">="},
    *                  {@code "BETWEEN"}, {@code "ONE_OF"}, {@code "NOT_ONE_OF"},
    *                  {@code "STARTING_WITH"}, {@code "CONTAINS"}, {@code "LIKE"},
    *                  {@code "NULL"}, {@code "NOT_NULL"}.
    *                  These are exactly the strings accepted by the {@code operation}
    *                  parameter of {@code add_filter} / {@code edit_condition}.
    * @param values      literal value(s) used in the condition -- a field-reference or
    *                    expression entry appears here too, collapsed to a plain,
    *                    indistinguishable-from-a-literal string (see {@code valueSpecs} for
    *                    its real, round-trippable identity)
    * @param junction    {@code "AND"} or {@code "OR"} — the junction that precedes
    *                    this condition in the list (may be {@code null} for the first item)
    * @param choiceQuery browse-query marker ({@code "table]:[column"}) for a {@code $(name)}
    *                    variable value's picker, if set; {@code null}/omitted otherwise
    * @param valueSpecs  the real identity of any non-literal {@code values} entry (field
    *                    reference or expression), indexed to match its position in
    *                    {@code values}; {@code null}/omitted when every value is a plain
    *                    literal or {@code $(name)} variable (Bug #76922)
    * @param negated     whether this condition is negated ({@code xc.isNegated()}), reported
    *                    for EVERY operator -- not just the three ({@code =}/{@code ONE_OF}/
    *                    {@code NULL}) whose negation is already encoded into {@code operation}
    *                    itself ({@code "!="}/{@code "NOT_ONE_OF"}/{@code "NOT_NULL"}). A
    *                    negated {@code BETWEEN}/{@code >}/{@code STARTING_WITH}/
    *                    {@code CONTAINS}/{@code LIKE} condition previously reported the SAME
    *                    {@code operation} string as its non-negated counterpart, with no way to
    *                    tell them apart from this model alone (Bug #77003 WSC-005). Feed this
    *                    straight back into {@code set_conditions}/{@code set_post_conditions}'s
    *                    own {@code negated} parameter on resubmit -- redundant but harmless for
    *                    the three operators that already encode it in {@code operation} too.
    * @param level       this condition item's own nesting level (0 = root), matching
    *                    {@code WorksheetMutationSupport.ConditionNode}'s write-side
    *                    {@code level} for a condition node 1:1 (Bug #77003 WSC-006).
    * @param junctionLevel the PRECEDING junction's own nesting level, present iff
    *                    {@code junction} is non-null -- matching
    *                    {@code WorksheetMutationSupport.JunctionSpec}'s write-side {@code level}
    *                    for a junction node 1:1. A condition list always alternates condition/
    *                    junction/condition/... nodes, so {@code junctionLevel} (junction node)
    *                    followed by {@code level} (this condition's own node) is enough to
    *                    reconstruct the exact write-side {@code ConditionNode} sequence -- e.g.
    *                    {@code (A=1 OR A=7) AND B=2} reads back as
    *                    {@code [level=1,A=1] [junction=OR,junctionLevel=1,level=1,A=7]
    *                    [junction=AND,junctionLevel=0,level=0,B=2]}, distinguishable from
    *                    {@code A=1 OR (A=7 AND B=2)}'s
    *                    {@code [level=0,A=1] [junction=OR,junctionLevel=0,level=1,A=7]
    *                    [junction=AND,junctionLevel=1,level=1,B=2]} -- and resubmitting each as
    *                    {@code set_conditions}' flat {@code conditions} array (one entry per
    *                    node, {@code level} field on each) reproduces the original filter.
    * @param of          only set on a ranking condition ranked by an aggregate (set_ranking's
    *                    {@code of}): that aggregate's alias, else its source column, i.e. the
    *                    spelling set_ranking/set_rankings accept back; when several aggregates
    *                    share that name, the view form (e.g. {@code Average(Qty)}) instead.
    *                    Absent for every other condition and for a ranking by the field itself.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record FilterModel(
      String field,
      String operation,
      List<String> values,
      String junction,
      String choiceQuery,
      List<ValueSpecModel> valueSpecs,
      boolean negated,
      int level,
      Integer junctionLevel,
      String of
   ) {}

   /**
    * Aggregation / group-by configuration for a table.
    *
    * @param groups     group-by dimensions
    * @param aggregates measure aggregate definitions
    * @param crosstab   whether the table is displayed as a crosstab (row/column headers)
    *                   rather than a flat grouped table — set via set_group_aggregate's
    *                   {@code crosstab} option
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record AggregateModel(
      List<GroupModel> groups, List<AggregateRefModel> aggregates, boolean crosstab) {

      /**
       * A single group-by dimension.
       *
       * @param field      source column name
       * @param dateLevel  the date grouping level applied directly to this group (e.g.
       *                   {@code "QUARTER"}), same vocabulary as set_group_aggregate's
       *                   {@code dateLevel} / add_date_range_column's {@code dateOption};
       *                   {@code null} for a plain (non-date-bucketed) group
       * @param timeSeries whether this group is treated as a time series (fills gaps in the
       *                   date range with empty rows), same as set_group_aggregate's
       *                   {@code timeSeries} flag on this group
       * @param namedGroup name of the named group assembly governing this group-by field, same
       *                   as set_group_aggregate's {@code namedGroup} option; {@code null} when
       *                   no named group is applied
       * @param column     the group key's actual column name in the table's grouped output, read
       *                   only: {@code "Year(D)"} for a group on a date-range column (whether made
       *                   with {@code dateLevel} or put directly on an existing range column),
       *                   {@code "D"} for a raw group, in the same qualification style as
       *                   {@code field}. {@code field} reports the wrapped base column for a
       *                   range-column group, so it cannot tell {@code D} from {@code Year(D)}
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public record GroupModel(String field, String dateLevel, boolean timeSeries,
                               String namedGroup, String column)
      {
         public GroupModel(String field, String dateLevel, boolean timeSeries, String namedGroup) {
            this(field, dateLevel, timeSeries, namedGroup, null);
         }
      }

      /**
       * A single aggregate measure.
       *
       * @param column  source column name
       * @param formula formula name (e.g. {@code "Sum"}, {@code "Count"})
       * @param alias   output alias; may be {@code null}
       * @param n       the N/P operand for a parametrized formula (e.g. {@code "NthLargest"},
       *                {@code "PthPercentile"}); {@code null} when the formula doesn't take one
       * @param percentageOf the Percentage setting, in set_group_aggregate's own vocabulary:
       *                {@code "group"} (Sub Total) or {@code "grand_total"}; {@code null} when
       *                the aggregate is not shown as a percentage
       * @param secondaryColumn the By column of First/Last or the With column of Correlation,
       *                Covariance and Weighted Average, as set_group_aggregate's
       *                {@code secondaryColumn}; {@code null} for a one-column formula
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public record AggregateRefModel(String column, String formula, String alias, Integer n,
                                      String percentageOf, String secondaryColumn) {}
   }

   /**
    * A sort directive on a single column.
    *
    * @param field column name
    * @param order {@code "ASC"} or {@code "DESC"}
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record SortModel(String field, String order) {}

   /**
    * A variable assembly in the worksheet.
    *
    * @param name         assembly (variable) name
    * @param label        display label; may be {@code null}
    * @param type         XSchema data-type string; may be {@code null}
    * @param defaultValue stringified default value; may be {@code null}
    * @param choices      the variable's "Values" picker, or {@code null} when no picker is
    *                     configured at all (a plain free-form/text-input variable) — not an
    *                     empty/default {@code ChoicesModel}
    * @param hidden       {@code true} for a hidden copy that backs a mirror (see
    *                     {@link MirrorModel}); {@code null} otherwise
    * @param defaultValueType {@code "value"} or {@code "expression"}; present only when the
    *                     variable has a default. For {@code "expression"}, {@code defaultValue}
    *                     is the JavaScript source
    * @param none         {@code true} when the variable has no default (no value node, or one
    *                     holding no value -- both are the Composer dialog's "None"); absent
    *                     otherwise
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record VariableModel(String name, String label, String type, String defaultValue,
                               ChoicesModel choices, Boolean hidden,
                               boolean primary, String defaultValueType, Boolean none)
   {
      public VariableModel(String name, String label, String type, String defaultValue,
                           ChoicesModel choices, Boolean hidden, boolean primary)
      {
         this(name, label, type, defaultValue, choices, hidden, primary, null, null);
      }
   }

   /**
    * A variable's enumerated "Values" picker, mirroring
    * {@code WorksheetMutationSupport.VariableChoicesSpec} field-for-field. Embedded
    * ({@code values}/{@code labels}) and query-mode ({@code table}/{@code labelColumn}/
    * {@code valueColumn}) sources are mutually exclusive, matching the write side.
    *
    * @param values       embedded picker values; {@code null} in query mode
    * @param labels       display labels parallel to {@code values}; {@code null} in query mode
    * @param table        worksheet table supplying picker rows (query mode); {@code null} in
    *                     embedded mode
    * @param labelColumn  column on {@code table} supplying each row's display label;
    *                     {@code null} in embedded mode
    * @param valueColumn  column on {@code table} supplying each row's underlying value;
    *                     {@code null} in embedded mode
    * @param displayStyle {@code "none"}, {@code "combobox"}, {@code "list"}, {@code "radio"},
    *                     or {@code "checkboxes"} — the same vocabulary {@code add_variable}/
    *                     {@code edit_variable} accept. {@code "date_combobox"} is also possible
    *                     here (StyleBI's native, non-agent Composer variable dialog can set it)
    *                     but is read-only: it is not one of the values {@code add_variable}/
    *                     {@code edit_variable} accept.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record ChoicesModel(List<String> values, List<String> labels, String table,
                              String labelColumn, String valueColumn, String displayStyle) {}

   /**
    * A named group assembly in the worksheet.
    *
    * @param name        assembly name
    * @param table       worksheet table this group is attached to via {@code table}+{@code column}
    *                    (mutually exclusive with {@code datasource} — never both non-null)
    * @param column      column on {@code table} (see {@code table})
    * @param datasource  datasource this group is scoped to via the datasource-scoped mode
    *                    (mutually exclusive with {@code table} — never both non-null)
    * @param logicalModel logical model name within {@code datasource}, when scoped to a logical-model
    *                     entity attribute rather than a physical table column
    * @param sourceTable entity name (when {@code logicalModel} is present) or physical table name,
    *                    within {@code datasource}
    * @param attribute   attribute/column name within {@code sourceTable}
    * @param type        data type this group is attached to (e.g. {@code "integer"}) when it is a
    *                    standalone type-attached group; mutually exclusive with every attachment
    *                    field above -- never both non-null
    * @param groupMappings list of group name to values mappings
    * @param groupOthers {@code true} if unmapped values are grouped as "Others"
    * @param hidden      {@code true} for a hidden copy that backs a mirror (see
    *                    {@link MirrorModel}); {@code null} otherwise
    * @param primary     {@code true} if this is the worksheet's primary assembly; always emitted
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record NamedGroupModel(
      String name,
      String table,
      String column,
      String datasource,
      String logicalModel,
      String sourceTable,
      String attribute,
      String type,
      List<GroupMappingModel> groupMappings,
      boolean groupOthers,
      Boolean hidden,
      boolean primary
   ) {}

   /**
    * A single group mapping inside a named group.
    *
    * @param groupName the name of the group
    * @param values    the values assigned to this group
    * @param operation how {@code values} is matched — any operator {@code add_named_group}'s
    *                  {@code operation} accepts (e.g. {@code STARTING_WITH}), or {@code null} when
    *                  it could not be determined from the underlying condition
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record GroupMappingModel(String groupName, List<String> values, String operation) {}
}
