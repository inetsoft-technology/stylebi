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
package inetsoft.report.composition.execution;

import inetsoft.mv.MVAssetQuery;
import inetsoft.report.composition.QueryTreeModel.QueryNode;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.JDBCQuery;
import inetsoft.util.Catalog;

import java.util.*;

/**
 * Adds to a query plan what the Query Plan dialog shows besides the description: the kind of
 * each step, where it runs, why it is not merged, the condition of a join, the operations
 * processed outside of its query, and a summary. It only reads the queries after {@link PreAssetQuery#getQueryPlan} built the plan, so it does
 * not change which queries are merged.
 */
public class QueryPlanDetails {
   private QueryPlanDetails(Catalog catalog) {
      this.catalog = catalog;
   }

   /**
    * Fill the details of a query plan.
    *
    * @param query the query that created the plan.
    * @param plan  the root of the plan.
    */
   public static void annotate(AssetQuery query, QueryNode plan) throws Exception {
      QueryPlanDetails details = new QueryPlanDetails(Catalog.getCatalog());
      details.annotateNode(query, plan);
      plan.setSummary(details.getSummary(plan, details.isMerged(query)));
   }

   /**
    * Remember a plan as it is before {@link #annotate} changes it.
    *
    * @return puts the plan back as it was, for when annotate fails part way.
    */
   public static Runnable saveState(QueryNode plan) {
      List<Runnable> restores = new ArrayList<>();
      saveState(plan, restores);
      return () -> restores.forEach(Runnable::run);
   }

   private static void saveState(QueryNode node, List<Runnable> restores) {
      List<String> notes = node.getNotes();
      List<String> operations = node.getOperations();

      // annotate replaces the lists, it does not change them
      restores.add(() -> {
         node.setNotes(notes);
         node.setOperations(operations);
         node.setStepType(null);
         node.setLocation(null);
         node.setKind(null);
         node.setSummary(null);
         node.setReason(null);
         node.setSuggestion(null);
         node.setJoinCondition(null);
      });

      for(QueryNode child : node.getNodes()) {
         saveState(child, restores);
      }
   }

   private void annotateNode(AssetQuery query, QueryNode node) throws Exception {
      String type = getStepType(query);
      QueryNode[] children = node.getNodes();
      node.setStepType(type);
      node.setLocation(getLocation(query, type));

      for(int i = 0; i < children.length; i++) {
         annotateNode(query.getChild(i), children[i]);
      }

      node.setKind(getKind(query, type, node.getLocation(), children));

      if(node.getNotes() == null) {
         node.setNotes(node.getDescription() == null ?
            List.of() : List.of(node.getDescription()));
      }

      // the merged path of the plan already listed its operations
      if(node.getOperations() == null) {
         // the cube description lists its own operations
         node.setOperations(MV.equals(type) || CUBE.equals(type) ?
            List.of() : getOperations(query));
      }

      if(JOIN.equals(type) && !(query.getTable() instanceof MergeJoinTableAssembly)) {
         List<String> condition = getJoinCondition((CompositeTableAssembly) query.getTable());
         node.setJoinCondition(condition.isEmpty() ? null : condition);
      }

      if(MEMORY.equals(node.getLocation())) {
         setReason(query, type, node);
      }

      // the sources of a merged query are part of its sql
      if(DATABASE.equals(node.getLocation()) && isMerged(query)) {
         for(QueryNode child : children) {
            setMergedIntoParent(child);
         }
      }
   }

   private void setMergedIntoParent(QueryNode node) {
      node.setLocation(DATABASE);
      node.setReason(null);
      node.setSuggestion(null);

      if(!node.getOperations().isEmpty()) {
         List<String> notes = new ArrayList<>(node.getNotes());
         notes.addAll(node.getOperations());
         node.setNotes(notes);
         node.setOperations(List.of());
      }

      for(QueryNode child : node.getNodes()) {
         setMergedIntoParent(child);
      }
   }

   /**
    * Say why a step is processed in memory, if a specific reason is known. The reason takes
    * the place of the note which only says that the step is not mergeable.
    */
   private void setReason(AssetQuery query, String type, QueryNode node) {
      MergeReason reason = switch(type) {
         case JOIN -> query.getTable() instanceof MergeJoinTableAssembly ?
            new MergeReason("join.mergeJoin", null) : query.getMergeReason();
         case CONCATENATION, MIRROR -> query.getMergeReason();
         // these are never merged
         case ROTATE, UNPIVOT -> new MergeReason(type, null);
         default -> null;
      };

      if(reason == null) {
         return;
      }

      Object[] names = reason.names();
      node.setReason(getString("common.plan.why." + reason.key(), names));

      if(reason.suggestion() != null) {
         node.setSuggestion(getString("common.plan.why." + reason.suggestion(), names));
      }

      String generic = catalog.getString(
         "common." + (CONCATENATION.equals(type) ? "concatenate" : type) + "Merge");
      node.setNotes(node.getNotes().stream().filter(note -> !note.equals(generic)).toList());
   }

   /**
    * The conditions of a join, one line for each, with the names of the columns as the user
    * sees them. A cross join has no columns.
    */
   private List<String> getJoinCondition(CompositeTableAssembly table) {
      TableAssembly[] tables = table.getTableAssemblies();
      List<String> names = Arrays.stream(tables).map(TableAssembly::getName).toList();
      List<String[]> pairs = new ArrayList<>();

      for(Enumeration<?> e = table.getOperatorTables(); e.hasMoreElements();) {
         pairs.add((String[]) e.nextElement());
      }

      // the pairs are kept in no order, list them in the order of the tables
      pairs.sort(Comparator.<String[]>comparingInt(pair -> names.indexOf(pair[0]))
                    .thenComparingInt(pair -> names.indexOf(pair[1])));
      List<String> lines = new ArrayList<>();
      // tables joined in different ways are only called a join, so an outer pair is marked
      boolean markOuter = "join".equals(getJoinType(table));

      for(String[] pair : pairs) {
         TableAssemblyOperator top = table.getOperator(pair[0], pair[1]);

         for(TableAssemblyOperator.Operator operator : top.getOperators()) {
            String symbol = getSymbol(operator.getOperation(), markOuter);

            if(symbol == null || operator.getLeftAttribute() == null ||
               operator.getRightAttribute() == null)
            {
               continue;
            }

            String left = getTableName(operator.getLeftTable(), pair[0]);
            String right = getTableName(operator.getRightTable(), pair[1]);
            String line = left + "." +
               getColumnName(tables, names.indexOf(left), operator.getLeftAttribute()) +
               " " + symbol + " " + right + "." +
               getColumnName(tables, names.indexOf(right), operator.getRightAttribute());
            lines.add(lines.isEmpty() ? line : getString("common.plan.andCondition", line));
         }
      }

      return lines;
   }

   /**
    * @return the symbol of a join on columns, null for the other operations. An outer join is
    * written as equal where the kind of its step names it, otherwise with the symbol of the
    * join editor.
    */
   private static String getSymbol(int operation, boolean markOuter) {
      return switch(operation) {
         case TableAssemblyOperator.INNER_JOIN -> "=";
         case TableAssemblyOperator.LEFT_JOIN -> markOuter ? "*=" : "=";
         case TableAssemblyOperator.RIGHT_JOIN -> markOuter ? "=*" : "=";
         case TableAssemblyOperator.FULL_JOIN -> markOuter ? "*=*" : "=";
         case TableAssemblyOperator.NOT_EQUAL_JOIN -> "\u2260";
         case TableAssemblyOperator.GREATER_JOIN -> ">";
         case TableAssemblyOperator.GREATER_EQUAL_JOIN -> "\u2265";
         case TableAssemblyOperator.LESS_JOIN -> "<";
         case TableAssemblyOperator.LESS_EQUAL_JOIN -> "\u2264";
         default -> null;
      };
   }

   /**
    * Get the table of one side of an operator, which may not name its tables.
    */
   private static String getTableName(String name, String pairName) {
      return name == null || name.isEmpty() || "null".equals(name) ? pairName : name;
   }

   private static String getColumnName(TableAssembly[] tables, int index, DataRef ref) {
      DataRef column = null;

      // the column of the table has its current alias
      if(index >= 0) {
         column = tables[index].getColumnSelection(true).findAttribute(ref);

         if(column == null) {
            column = tables[index].getColumnSelection(false).findAttribute(ref);
         }
      }

      column = column == null ? ref : column;
      String alias = column instanceof ColumnRef ? ((ColumnRef) column).getAlias() : null;

      return alias == null || alias.isEmpty() ? column.getAttribute() : alias;
   }

   /**
    * The same condition as the one used to execute the query, see
    * {@link AssetQuery#getBaseTableLens}.
    */
   private boolean isMerged(AssetQuery query) throws Exception {
      return !(query instanceof MVAssetQuery) && query.isSourceMergeable() &&
         query.isMergePreferred();
   }

   private String getStepType(AssetQuery query) {
      if(query instanceof MVAssetQuery) {
         return MV;
      }
      else if(query instanceof EmbeddedQuery) {
         return query.getTable() instanceof SnapshotEmbeddedTableAssembly ? SNAPSHOT : EMBEDDED;
      }
      else if(query instanceof DataQuery) {
         return DATA;
      }
      else if(query instanceof CubeQuery) {
         return CUBE;
      }
      else if(query instanceof TabularBoundQuery) {
         return TABULAR;
      }
      else if(query instanceof BoundQuery) {
         return QUERY;
      }
      else if(query instanceof JoinQuery) {
         return JOIN;
      }
      else if(query instanceof ConcatenatedQuery) {
         return CONCATENATION;
      }
      else if(query instanceof MirrorQuery) {
         return MIRROR;
      }
      else if(query instanceof RotatedQuery) {
         return ROTATE;
      }
      else if(query instanceof UnpivotQuery) {
         return UNPIVOT;
      }

      return OTHER;
   }

   /**
    * @return "database", "memory", or null if neither is known to be true.
    */
   private String getLocation(AssetQuery query, String type) throws Exception {
      switch(type) {
      case MV:
      case CUBE:
      case TABULAR:
      case OTHER:
         return null;
      case EMBEDDED:
      case SNAPSHOT:
      case DATA:
         return MEMORY;
      default:
         if(isMerged(query)) {
            return DATABASE;
         }

         // a bound query which is not merged still runs its own query in the source
         if(query instanceof BoundQuery) {
            return ((BoundQuery) query).xquery instanceof JDBCQuery ? DATABASE : null;
         }

         return MEMORY;
      }
   }

   private String getKind(AssetQuery query, String type, String location, QueryNode[] children) {
      TableAssembly table = query.getTable();

      switch(type) {
      case QUERY:
         return getQueryKind(table, location);
      case JOIN:
         return getString("common.plan.kind." + getJoinType((CompositeTableAssembly) table),
                          getNames(children));
      case CONCATENATION:
         return getString("common.plan.kind." +
                             getConcatenationType((CompositeTableAssembly) table),
                          getNames(children));
      case MIRROR:
      case ROTATE:
      case UNPIVOT:
         return getString("common.plan.kind." + type, getNames(children));
      default:
         return catalog.getString("common.plan.kind." + type);
      }
   }

   private String getQueryKind(TableAssembly table, String location) {
      if(location == null) {
         return catalog.getString("common.plan.kind.externalQuery");
      }

      if(table instanceof SQLBoundTableAssembly) {
         return catalog.getString("common.plan.kind.sqlQuery");
      }

      SourceInfo source = table instanceof BoundTableAssembly ?
         ((BoundTableAssembly) table).getSourceInfo() : null;

      if(source == null || source.getSource() == null) {
         return catalog.getString("common.plan.kind.databaseQuery");
      }

      String key = source.getType() == XSourceInfo.MODEL ? "common.plan.kind.modelQuery" :
         source.getType() == XSourceInfo.PHYSICAL_TABLE ? "common.plan.kind.tableQuery" :
         "common.plan.kind.namedQuery";

      return getString(key, source.getSource());
   }

   private String getJoinType(CompositeTableAssembly table) {
      if(table instanceof MergeJoinTableAssembly) {
         return "mergeJoin";
      }

      Set<String> types = new HashSet<>();

      for(Enumeration<?> e = table.getOperators(); e.hasMoreElements();) {
         TableAssemblyOperator operator = (TableAssemblyOperator) e.nextElement();

         if(operator.isCrossJoin()) {
            types.add("crossJoin");
         }
         else if(operator.isFullJoin()) {
            types.add("fullJoin");
         }
         else if(operator.isOuterJoin()) {
            types.add(operator.getKeyOperation() == TableAssemblyOperator.LEFT_JOIN ?
               "leftJoin" : operator.getKeyOperation() == TableAssemblyOperator.RIGHT_JOIN ?
               "rightJoin" : "outerJoin");
         }
         else {
            types.add("join");
         }
      }

      // tables joined in different ways are only called a join
      return types.size() == 1 ? types.iterator().next() : "join";
   }

   private String getConcatenationType(CompositeTableAssembly table) {
      Set<String> types = new HashSet<>();

      for(Enumeration<?> e = table.getOperators(); e.hasMoreElements();) {
         TableAssemblyOperator operator = (TableAssemblyOperator) e.nextElement();
         int operation = operator.getKeyOperation();
         types.add(operation == TableAssemblyOperator.UNION ? "union" :
                   operation == TableAssemblyOperator.INTERSECT ? "intersect" :
                   operation == TableAssemblyOperator.MINUS ? "minus" : "concatenation");
      }

      return types.size() == 1 ? types.iterator().next() : "concatenation";
   }

   private String getNames(QueryNode[] children) {
      return join(Arrays.stream(children).map(QueryNode::getName).toList());
   }

   private String join(List<String> items) {
      int size = items.size();

      if(size < 2) {
         return size == 0 ? "" : items.get(0);
      }

      return getString("common.plan.and",
                       String.join(", ", items.subList(0, size - 1)), items.get(size - 1));
   }

   /**
    * The operations of a step whose query does not include them.
    */
   private List<String> getOperations(AssetQuery query) throws Exception {
      TableAssembly table = query.getTable();
      List<String> operations = new ArrayList<>();
      AggregateInfo group = query.getAggregateInfo();
      boolean pushed = query instanceof MirrorQuery && ((MirrorQuery) query).isConditionPushed();
      ConditionList having = query.getPostConditionList().getConditionList();

      if(!pushed && !query.getPreConditionList().isEmpty() || !having.isEmpty()) {
         operations.add(catalog.getString("Filter"));
      }

      if(!group.isEmpty()) {
         operations.add(catalog.getString("Grouping"));
      }

      if(isSorted(query, group)) {
         operations.add(catalog.getString("Sorting"));
      }

      if(!query.getRankingConditionList().isEmpty() && !group.isCrosstab()) {
         operations.add(catalog.getString("Ranking"));
      }

      // distinct is not applied to grouped data
      if(table.isDistinct() && group.isEmpty()) {
         operations.add(catalog.getString("Distinct"));
      }

      List<String> formulas = new ArrayList<>();
      ColumnSelection columns = table.getColumnSelection();

      for(int i = 0; i < columns.getAttributeCount(); i++) {
         DataRef column = columns.getAttribute(i);

         if(column instanceof ColumnRef && ((ColumnRef) column).isExpression()) {
            formulas.add(column.toString());
         }
      }

      if(!formulas.isEmpty()) {
         operations.add(getString("common.plan.formula", String.join(", ", formulas)));
      }

      return operations;
   }

   /**
    * Check if the user sorts the step.
    */
   private boolean isSorted(AssetQuery query, AggregateInfo group) {
      // the sort of the table is the group order if merge() set the sort of the user aside
      if(query.userSort != null) {
         return PreAssetQuery.hasSort(query.userSort);
      }

      SortInfo sort = query.getTable().getSortInfo();

      if(group.isEmpty()) {
         return PreAssetQuery.hasSort(sort);
      }

      // only a sort on a group or an aggregate applies to grouped data
      return Arrays.stream(sort.getSorts()).anyMatch(
         ref -> ref.getOrder() != XConstants.SORT_NONE &&
            (group.getGroup(ref) != null || group.getAggregate(ref) != null));
   }

   /**
    * Describe how the result of the plan is produced.
    *
    * @param root   the root of the plan.
    * @param merged true if the query of the root is merged into the query of its source.
    */
   private String getSummary(QueryNode root, boolean merged) {
      boolean processed = !root.getOperations().isEmpty();

      if(DATABASE.equals(root.getLocation())) {
         if(processed) {
            return catalog.getString("common.plan.summary.databaseProcessed");
         }

         // the result of a query which is not merged is post processed, so the database is not
         // said to do all of it
         return merged ? catalog.getString("common.plan.summary.database") :
            getString("common.plan.summary.single",
                      catalog.getString("common.plan.source.databaseQuery"));
      }

      Map<String, Set<String>> sources = new LinkedHashMap<>();
      Set<String> combined = new HashSet<>();
      countSources(root, sources, combined);
      List<String> parts = new ArrayList<>();

      sources.forEach((source, queries) -> parts.add(queries.size() == 1 ?
         catalog.getString("common.plan.source." + source) :
         getString("common.plan.sources." + source, queries.size())));

      String list = join(parts);
      String key;

      if(root.getNodes().length == 0) {
         key = !MEMORY.equals(root.getLocation()) ? "common.plan.summary.single" :
            processed ? "common.plan.summary.processed" : "common.plan.summary.held";
      }
      else if(combined.contains(JOIN) && !combined.contains(CONCATENATION)) {
         key = "common.plan.summary.joined";
      }
      else if(combined.contains(JOIN) || combined.contains(CONCATENATION)) {
         key = "common.plan.summary.combined";
      }
      else {
         key = "common.plan.summary.processed";
      }

      return getString(key, list);
   }

   /**
    * Count the sources of the steps processed in memory. A step that runs in the database is
    * one query, with all the steps below it. A table which is used in several places of the plan
    * is counted once.
    */
   private void countSources(QueryNode node, Map<String, Set<String>> sources,
                             Set<String> combined)
   {
      QueryNode[] children = node.getNodes();

      // the same table with another sql, e.g. with a filter pushed into it, is another query
      String source = node.getName() + "\n" + node.getSqlText();

      if(DATABASE.equals(node.getLocation())) {
         sources.computeIfAbsent("databaseQuery", key -> new HashSet<>()).add(source);
      }
      else if(children.length == 0) {
         sources.computeIfAbsent(node.getStepType(), key -> new HashSet<>()).add(source);
      }
      else {
         combined.add(node.getStepType());

         for(QueryNode child : children) {
            countSources(child, sources, combined);
         }
      }
   }

   private String getString(String key, Object... params) {
      return catalog.getString(key, params);
   }

   public static final String DATABASE = "database";
   public static final String MEMORY = "memory";

   private static final String QUERY = "query";
   private static final String EMBEDDED = "embedded";
   private static final String SNAPSHOT = "snapshot";
   private static final String DATA = "data";
   private static final String CUBE = "cube";
   private static final String TABULAR = "tabular";
   private static final String MV = "mv";
   private static final String JOIN = "join";
   private static final String CONCATENATION = "concatenation";
   private static final String MIRROR = "mirror";
   private static final String ROTATE = "rotate";
   private static final String UNPIVOT = "unpivot";
   private static final String OTHER = "other";

   private final Catalog catalog;
}
