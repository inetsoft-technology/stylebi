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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.composition.QueryTreeModel.QueryNode;
import inetsoft.test.*;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Catalog;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static inetsoft.report.composition.execution.MergeableFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What the Query Plan dialog is told about each step of a plan (Redmine 85960): where it runs,
 * its SQL, the operations processed outside of its query and the summary of the plan.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  MergeableFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class QueryPlanDetailsTest {
   // criteria 1b, 2c, 3a
   @Test
   void joinOfADatabaseTableAndAnEmbeddedTableIsInMemory() throws Exception {
      Built built = simple("h2");
      TableAssembly join = built.join("J1", TableAssemblyOperator.INNER_JOIN, built.table,
                                      built.embedded("E1"));

      QueryNode plan = plan(built, join);

      assertEquals("memory", plan.getLocation());
      assertEquals("database", child(plan, 0).getLocation());
      assertEquals("memory", child(plan, 1).getLocation());
      assertEquals("1 database query and 1 embedded table, joined in memory.",
                   plan.getSummary());
      assertEquals("Join of T1 and E1", plan.getKind());
      assertEquals("Data stored in the worksheet", child(plan, 1).getKind());
      assertNull(plan.getSqlText());
      assertNull(child(plan, 1).getSqlText());
      assertSql(child(plan, 0));
      // criteria 6c, 6e
      // 86314: the reason for "why in memory" takes the place of "join is not mergeable."
      assertEquals(List.of(), plan.getNotes());
      assertEquals(List.of("Embedded Data."), child(plan, 1).getNotes());
   }

   // criterion 3e
   @Test
   void mergedJoinRunsInTheDatabase() throws Exception {
      Built built = simple("postgresql");
      TableAssembly join = built.join(
         "J1", TableAssemblyOperator.INNER_JOIN, built.table,
         built.addTable("T2", "postgresql", integer("k"), integer("v")));

      QueryNode plan = plan(built, join);

      assertEquals("database", plan.getLocation());
      assertEquals("database", child(plan, 0).getLocation());
      assertEquals("database", child(plan, 1).getLocation());
      assertEquals("Runs in the database as 1 query.", plan.getSummary());
      assertSql(plan);
      assertTrue(plan.getOperations().isEmpty());
      assertTrue(plan.getNotes().contains(getString("common.queryMergeOK")));
   }

   // criterion 3b
   @Test
   void joinOfTablesOfTwoDataSourcesIsInMemory() throws Exception {
      Built built = simple("postgresql");
      TableAssembly join = built.join(
         "J1", TableAssemblyOperator.LEFT_JOIN, built.table,
         built.addTable("T2", "oracle", integer("k"), integer("v")));

      QueryNode plan = plan(built, join);

      assertEquals("memory", plan.getLocation());
      assertEquals("database", child(plan, 0).getLocation());
      assertEquals("database", child(plan, 1).getLocation());
      assertEquals("2 database queries, joined in memory.", plan.getSummary());
      assertEquals("Left outer join of T1 and T2", plan.getKind());
   }

   // criteria 3c, 5a, 5b
   @Test
   void mirrorOfATableWithAScriptColumnIsInMemory() throws Exception {
      Built built = build("h2", integer("k"), integer("v"),
                          scriptColumn("twice", "field['k'] * 2"));
      MirrorTableAssembly mirror = built.mirror("M1", built.table);
      mirror.setPreConditionList(conditions(integer("k")));

      QueryNode plan = plan(built, mirror);
      QueryNode base = child(plan, 0);

      assertEquals("memory", plan.getLocation());
      assertEquals(List.of(getString("Filter")), plan.getOperations());
      assertEquals("database", base.getLocation());
      assertEquals(1, base.getOperations().size());
      assertTrue(base.getOperations().get(0).contains("twice"), base.getOperations().toString());
      assertSql(base);
      assertFalse(base.getSqlText().contains("post"), base.getSqlText());
      assertEquals("1 database query, processed in memory.", plan.getSummary());
   }

   // criteria 3d
   @Test
   void unionThatIsNotMergedIsInMemory() throws Exception {
      Built built = simple("derby");
      TableAssembly union = built.concatenate(
         "U1", TableAssemblyOperator.UNION, built.table, built.embedded("E1"));

      QueryNode plan = plan(built, union);

      assertEquals("memory", plan.getLocation());
      assertEquals("Union of T1 and E1", plan.getKind());
      assertEquals("1 database query and 1 embedded table, combined in memory.",
                   plan.getSummary());
   }

   // criterion 3f: a bound query which is not merged still runs in the database
   @Test
   void tableWhichCannotBeMergedStillRunsInTheDatabase() throws Exception {
      Built built = simple("derby");
      built.table.setSQLMergeable(false);
      built.table.setPreConditionList(conditions(integer("k")));
      built.table.setDistinct(true);

      QueryNode plan = plan(built, built.table);

      assertEquals("database", plan.getLocation());
      assertSql(plan);
      assertEquals(List.of(getString("common.plan.queryPostProcessed")), plan.getNotes());
      assertEquals(List.of(getString("Filter"), getString("Distinct")), plan.getOperations());
      assertEquals("1 database query, then processed in memory.", plan.getSummary());
   }

   @Test
   void distinctOfAFullyMergedQueryIsNotAnOperationAfterIt() throws Exception {
      Built built = simple("h2");
      built.table.setDistinct(true);

      QueryNode plan = plan(built, built.table);

      assertTrue(plan.getOperations().isEmpty(), plan.getOperations().toString());
      assertEquals("Runs in the database as 1 query.", plan.getSummary());
   }

   // criterion 5a: H2 sorts in memory, the description has no sentence for it
   @Test
   void sortLeftInMemoryIsListed() throws Exception {
      Built built = simple("h2");
      SortInfo sort = new SortInfo();
      SortRef ref = new SortRef(integer("k"));
      ref.setOrder(XConstants.SORT_ASC);
      sort.addSort(ref);
      built.table.setSortInfo(sort);

      QueryNode plan = plan(built, built.table);

      assertFalse(plan.getSqlText().toLowerCase().contains("order by"), plan.getSqlText());
      assertEquals(List.of(getString("common.orderByMerge")), plan.getOperations());
   }

   @Test
   void sortMergedIntoTheSqlIsNotListed() throws Exception {
      Built built = simple("postgresql");
      SortInfo sort = new SortInfo();
      SortRef ref = new SortRef(integer("k"));
      ref.setOrder(XConstants.SORT_ASC);
      sort.addSort(ref);
      built.table.setSortInfo(sort);

      QueryNode plan = plan(built, built.table);

      assertTrue(plan.getSqlText().toLowerCase().contains("order by"), plan.getSqlText());
      assertTrue(plan.getOperations().isEmpty(), plan.getOperations().toString());
   }

   // criterion 5a: a step which is not merged is sorted in memory
   @Test
   void sortOfAStepWhichIsNotMergedIsListed() throws Exception {
      Built built = build("h2", integer("k"), integer("v"),
                          scriptColumn("twice", "field['k'] * 2"));
      MirrorTableAssembly mirror = built.mirror("M1", built.table);
      mirror.setSortInfo(sortBy(integer("k"), XConstants.SORT_ASC));

      QueryNode plan = plan(built, mirror);

      assertEquals("memory", plan.getLocation());
      assertEquals(List.of(getString("Sorting")), plan.getOperations());
   }

   @Test
   void sortOfAnEmbeddedTableIsListed() throws Exception {
      Built built = simple("h2");
      EmbeddedTableAssembly table = built.embedded("E1");
      table.setSortInfo(sortBy(integer("k"), XConstants.SORT_DESC));

      assertEquals(List.of(getString("Sorting")), plan(built, table).getOperations());
   }

   // the group order which the query adds is not a sort of the user
   @Test
   void groupOrderIsNotListedAsASort() throws Exception {
      Built built = simple("derby");
      built.table.setSQLMergeable(false);
      built.table.setAggregateInfo(groupByK());

      assertEquals(List.of(getString("Grouping")), plan(built, built.table).getOperations());
   }

   @Test
   void sortOfAGroupedStepIsListed() throws Exception {
      Built built = simple("derby");
      built.table.setSQLMergeable(false);
      built.table.setAggregateInfo(groupByK());
      built.table.setSortInfo(sortBy(integer("k"), XConstants.SORT_DESC));

      assertEquals(List.of(getString("Grouping"), getString("Sorting")),
                   plan(built, built.table).getOperations());
   }

   // the step runs its query in the database, and its result is post processed
   @Test
   void unmergedQueryIsNotSaidToRunWhollyInTheDatabase() throws Exception {
      Built built = simple("derby");
      built.table.setSQLMergeable(false);

      QueryNode plan = plan(built, built.table);

      assertEquals("database", plan.getLocation());
      assertTrue(plan.getOperations().isEmpty());
      assertEquals("1 database query.", plan.getSummary());
   }

   @Test
   void aTableUsedTwiceIsOneDatabaseQuery() throws Exception {
      Built built = simple("derby");
      TableAssembly first = built.join("J1", TableAssemblyOperator.INNER_JOIN, built.table,
                                       built.embedded("E1"));
      TableAssembly second = built.join("J2", TableAssemblyOperator.INNER_JOIN, built.table,
                                        built.embedded("E2"));
      TableAssembly union = built.concatenate("U1", TableAssemblyOperator.UNION, first, second);

      QueryNode plan = plan(built, union);

      assertEquals("1 database query and 2 embedded tables, combined in memory.",
                   plan.getSummary());
   }

   // criteria C2, N1: what the MV definition and the cache keys are made of does not change
   @Test
   void detailsDoNotChangeThePlanContent() throws Exception {
      Built built = simple("h2");
      TableAssembly join = built.join("J1", TableAssemblyOperator.INNER_JOIN, built.table,
                                      built.embedded("E1"));
      AssetQuery query = built.queryOf(join);
      QueryNode plan = query.getQueryPlan();
      StringBuilder before = new StringBuilder();
      plan.writeContent(before);

      QueryPlanDetails.annotate(query, plan);
      StringBuilder after = new StringBuilder();
      plan.writeContent(after);

      assertEquals(before.toString(), after.toString());

      JsonNode json = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(plan));
      assertEquals("memory", json.get("location").asText());
      assertEquals(plan.getSummary(), json.get("summary").asText());
      assertEquals(child(plan, 0).getSqlText(), json.get("nodes").get(0).get("sqlText").asText());
   }

   private static QueryNode plan(Built built, TableAssembly table) throws Exception {
      AssetQuery query = built.queryOf(table);
      query.setLevel(0);
      QueryNode plan = query.getQueryPlan();
      QueryPlanDetails.annotate(query, plan);
      return plan;
   }

   private static QueryNode child(QueryNode node, int index) {
      return node.getNodes()[index];
   }

   /** The step has the SQL which its description shows, without the other messages. */
   private static void assertSql(QueryNode node) {
      assertNotNull(node.getSqlText());
      assertTrue(node.getSqlText().toLowerCase().startsWith("select"), node.getSqlText());
      assertTrue(node.getDescription().contains(node.getSqlText()), node.getDescription());
   }

   private static String getString(String key) {
      return Catalog.getCatalog().getString(key);
   }

   private static SortInfo sortBy(ColumnRef column, int order) {
      SortRef ref = new SortRef(column);
      ref.setOrder(order);
      SortInfo sort = new SortInfo();
      sort.addSort(ref);
      return sort;
   }

   private static AggregateInfo groupByK() {
      AggregateInfo info = new AggregateInfo();
      info.addGroup(new GroupRef(integer("k")));
      info.addAggregate(new AggregateRef(integer("v"), AggregateFormula.SUM));
      return info;
   }

   private static ConditionList conditions(ColumnRef column) {
      AssetCondition condition = new AssetCondition(XSchema.INTEGER);
      condition.setOperation(XCondition.EQUAL_TO);
      condition.addValue(1);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(column, condition, 0));
      return list;
   }
}
