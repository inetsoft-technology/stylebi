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
import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.util.Catalog;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;

import static inetsoft.report.composition.execution.MergeableFixture.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Why a step of a query plan is processed in memory, and the condition of a join written with
 * column names (Redmine 86314).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  MergeableFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class QueryPlanReasonsTest {
   // criteria 1a, 1d
   @Test
   void joinWithAnEmbeddedTableNamesIt() throws Exception {
      Built built = simple("h2");
      TableAssembly join = built.join("J1", TableAssemblyOperator.INNER_JOIN, built.table,
                                      built.embedded("E1"));

      QueryNode plan = plan(built, join);

      assertEquals("E1 is not in the database, so the database cannot join it.",
                   plan.getReason());
      assertEquals("To join in the database, store E1 there as a table.", plan.getSuggestion());
      // the reason takes the place of "join is not mergeable."
      assertEquals(List.of(), plan.getNotes());
      // criteria 1h, 1i: no reason for a data leaf or a database step
      assertNull(child(plan, 0).getReason());
      assertNull(child(plan, 1).getReason());
      // the classic description keeps today's text
      assertTrue(plan.getDescription().contains(getString("common.joinMerge")));
   }

   // criterion 1d: "store it there" needs the other tables to be in one database
   @Test
   void joinOfTwoEmbeddedTablesHasNoSuggestion() throws Exception {
      Built built = simple("h2");
      TableAssembly join = built.join("J1", TableAssemblyOperator.INNER_JOIN,
                                      built.embedded("E1"), built.embedded("E2"));

      QueryNode plan = plan(built, join);

      assertEquals("E1 is not in the database, so the database cannot join it.",
                   plan.getReason());
      assertNull(plan.getSuggestion());
   }

   // criterion 1e
   @Test
   void joinOfTwoDataSourcesSaysSo() throws Exception {
      Built built = simple("postgresql");
      TableAssembly join = built.join(
         "J1", TableAssemblyOperator.INNER_JOIN, built.table,
         built.addTable("T2", "oracle", integer("k"), integer("v")));

      QueryNode plan = plan(built, join);

      assertEquals("T1 and T2 use different data sources, so the database cannot join them.",
                   plan.getReason());
      assertEquals("To join in the database, the tables need to be in one data source.",
                   plan.getSuggestion());
   }

   // criterion 1c
   @Test
   void joinOfATableWhichCannotBeMergedNamesIt() throws Exception {
      Built built = simple("postgresql");
      SQLBoundTableAssembly other =
         built.addTable("T2", "postgresql", integer("k"), integer("v"));
      TableAssembly join = built.join("J1", TableAssemblyOperator.INNER_JOIN, built.table, other);
      other.setSQLMergeable(false);

      QueryNode plan = plan(built, join);

      assertEquals("T2 cannot be merged into one query, so the database cannot join it.",
                   plan.getReason());
      assertNull(plan.getSuggestion());
   }

   // criterion 1f: H2 has no max rows in a sub query
   @Test
   void joinOfATableWithMaxRowsSaysSo() throws Exception {
      Built built = simple("h2");
      SQLBoundTableAssembly other = built.addTable("T2", "h2", integer("k"), integer("v"));
      TableAssembly join = built.join("J1", TableAssemblyOperator.INNER_JOIN, built.table, other);
      other.setMaxRows(10);

      QueryNode plan = plan(built, join);

      assertEquals("T2 has a max-row limit, which the database cannot apply in a join.",
                   plan.getReason());
      assertEquals("To join in the database, T2 needs to have no max-row limit.",
                   plan.getSuggestion());
   }

   // criterion 1f: the limit of the server property join.table.maxrows
   @Test
   void joinWithTheServerRowLimitSaysSo() throws Exception {
      Built built = simple("h2");
      TableAssembly join = built.join(
         "J1", TableAssemblyOperator.INNER_JOIN, built.table,
         built.addTable("T2", "h2", integer("k"), integer("v")));
      String old = SreeEnv.getProperty("join.table.maxrows");
      SreeEnv.setProperty("join.table.maxrows", "5");

      try {
         QueryNode plan = plan(built, join);

         assertEquals("The server limits the rows of joined tables, which the database cannot " +
                      "apply in a join.", plan.getReason());
         assertNull(plan.getSuggestion());
      }
      finally {
         SreeEnv.setProperty("join.table.maxrows", old);
      }
   }

   // criterion 1g
   @Test
   void joinOnADatabaseWithoutSubQueriesSaysSo() throws Exception {
      Built built = simple("informix");
      TableAssembly join = built.join(
         "J1", TableAssemblyOperator.INNER_JOIN, built.table,
         built.addTable("T2", "informix", integer("k"), integer("v")));

      QueryNode plan = plan(built, join);

      assertEquals("memory", plan.getLocation());
      assertEquals("The database does not support sub-queries in FROM, so it cannot join " +
                   "these tables.", plan.getReason());
   }

   @Test
   void mergeJoinIsAlwaysInMemoryAndHasNoCondition() throws Exception {
      Built built = simple("postgresql");
      SQLBoundTableAssembly other =
         built.addTable("T2", "postgresql", integer("k"), integer("v"));
      TableAssemblyOperator operator = operator(
         TableAssemblyOperator.MERGE_JOIN, built.table, other);
      MergeJoinTableAssembly join = new MergeJoinTableAssembly(
         built.ws, "J1", new TableAssembly[] { built.table, other },
         new TableAssemblyOperator[] { operator });
      init(built, join);

      QueryNode plan = plan(built, join);

      assertEquals("A merge join is always done in memory.", plan.getReason());
      // criterion 3c
      assertNull(plan.getJoinCondition());
   }

   @Test
   void fullOuterJoinOnADatabaseWithoutItSaysSo() throws Exception {
      Built built = simple("h2");
      TableAssembly join = built.join(
         "J1", TableAssemblyOperator.FULL_JOIN, built.table,
         built.addTable("T2", "h2", integer("k"), integer("v")));

      QueryNode plan = plan(built, join);

      assertEquals("The database does not support a full outer join of T1 and T2.",
                   plan.getReason());
   }

   // criterion 2a
   @Test
   void mirrorOfATableWhichCannotBeMergedNamesIt() throws Exception {
      Built built = simple("h2");
      MirrorTableAssembly mirror = built.mirror("M1", built.table);
      built.table.setSQLMergeable(false);

      QueryNode plan = plan(built, mirror);

      assertEquals("T1 cannot be merged into one query, so this step is processed in memory.",
                   plan.getReason());
      assertEquals(List.of(), plan.getNotes());
   }

   // criterion 2a
   @Test
   void mirrorOfAnEmbeddedTableSaysThatItIsNotInTheDatabase() throws Exception {
      Built built = simple("h2");
      QueryNode plan = plan(built, built.mirror("M1", built.embedded("E1")));

      assertEquals("E1 is not in the database, so this step is processed in memory.",
                   plan.getReason());
   }

   // criterion 2a
   @Test
   void mirrorOnADatabaseWithoutSubQueriesSaysSo() throws Exception {
      Built built = simple("informix");
      QueryNode plan = plan(built, built.mirror("M1", built.table));

      assertEquals("The database does not support sub-queries in FROM, so this step is " +
                   "processed in memory.", plan.getReason());
   }

   // criterion 2a
   @Test
   void mirrorOfATableWithMaxRowsSaysSo() throws Exception {
      Built built = simple("h2");
      MirrorTableAssembly mirror = built.mirror("M1", built.table);
      built.table.setMaxRows(10);

      QueryNode plan = plan(built, mirror);

      assertEquals("T1 has a max-row limit, which the database cannot apply here.",
                   plan.getReason());
      assertEquals("To run this step in the database, T1 needs to have no max-row limit.",
                   plan.getSuggestion());
   }

   // criterion 2b
   @Test
   void unionWithAnEmbeddedTableNamesIt() throws Exception {
      Built built = simple("postgresql");
      QueryNode plan = plan(built, built.concatenate(
         "U1", TableAssemblyOperator.UNION, built.table, built.embedded("E1")));

      assertEquals("E1 is not in the database, so the database cannot combine it.",
                   plan.getReason());
      assertEquals("To combine the tables in the database, store E1 there as a table.",
                   plan.getSuggestion());
      assertEquals(List.of(), plan.getNotes());
   }

   // criterion 2b
   @Test
   void unionOfTwoDataSourcesSaysSo() throws Exception {
      Built built = simple("postgresql");
      QueryNode plan = plan(built, built.concatenate(
         "U1", TableAssemblyOperator.UNION, built.table,
         built.addTable("T2", "oracle", integer("k"), integer("v"), string("name"))));

      assertEquals("T1 and T2 use different data sources, so the database cannot combine them.",
                   plan.getReason());
   }

   // criterion 2b
   @Test
   void unionOnADatabaseWithoutItSaysSo() throws Exception {
      Built built = simple("derby");
      QueryNode plan = plan(built, built.concatenate(
         "U1", TableAssemblyOperator.UNION, built.table,
         built.addTable("T2", "derby", integer("k"), integer("v"), string("name"))));

      assertEquals("The database does not support this way of combining tables.",
                   plan.getReason());
   }

   // criterion 2b
   @Test
   void unionOfATableWhichCannotBeMergedNamesIt() throws Exception {
      Built built = simple("postgresql");
      SQLBoundTableAssembly other =
         built.addTable("T2", "postgresql", integer("k"), integer("v"), string("name"));
      TableAssembly union = built.concatenate(
         "U1", TableAssemblyOperator.UNION, built.table, other);
      other.setSQLMergeable(false);

      assertEquals("T2 cannot be merged into one query, so the database cannot combine it.",
                   plan(built, union).getReason());
   }

   // criterion 2b
   @Test
   void unionOfATableWithMaxRowsSaysSo() throws Exception {
      Built built = simple("h2");
      SQLBoundTableAssembly other =
         built.addTable("T2", "h2", integer("k"), integer("v"), string("name"));
      TableAssembly union = built.concatenate(
         "U1", TableAssemblyOperator.UNION, built.table, other);
      other.setMaxRows(10);

      QueryNode plan = plan(built, union);

      assertEquals("T2 has a max-row limit, which the database cannot apply when it combines " +
                   "tables.", plan.getReason());
      assertEquals("To combine the tables in the database, T2 needs to have no max-row limit.",
                   plan.getSuggestion());
   }

   // criteria 2c, 2d
   @Test
   void unpivotAndRotationAreAlwaysInMemory() throws Exception {
      Built built = simple("postgresql");
      UnpivotTableAssembly unpivot = new UnpivotTableAssembly(built.ws, "P1", built.table);
      init(built, unpivot);
      RotatedTableAssembly rotated = new RotatedTableAssembly(built.ws, "R1", built.table);
      init(built, rotated);

      QueryNode plan = plan(built, unpivot);
      assertEquals("Unpivot is always done in memory.", plan.getReason());
      assertFalse(plan.getNotes().contains(getString("common.unpivotMerge")));

      plan = plan(built, rotated);
      assertEquals("Rotation is always done in memory.", plan.getReason());
      assertFalse(plan.getNotes().contains(getString("common.rotateMerge")));
   }

   // criterion 2e: no specific reason, today's text and no box
   @Test
   void stepWithoutASpecificReasonKeepsTodaysNote() throws Exception {
      Built built = simple("postgresql");
      TableAssembly join = built.join(
         "J1", TableAssemblyOperator.INNER_JOIN, built.table,
         built.addTable("T2", "postgresql", integer("k"), integer("v")));
      join.setSQLMergeable(false);
      MirrorTableAssembly mirror = built.mirror("M1", built.table);
      mirror.setSQLMergeable(false);

      QueryNode plan = plan(built, join);
      assertEquals("memory", plan.getLocation());
      assertNull(plan.getReason());
      assertNull(plan.getSuggestion());
      assertEquals(List.of(getString("common.joinMerge")), plan.getNotes());

      plan = plan(built, mirror);
      assertNull(plan.getReason());
      assertEquals(List.of(getString("common.mirrorMerge")), plan.getNotes());
   }

   // criteria 3a, 3d: two comparisons of one pair, with the aliases of the columns
   @Test
   void conditionIsWrittenWithColumnNames() throws Exception {
      Built built = simple("h2");
      EmbeddedTableAssembly limits = built.embedded("Limits");
      alias(limits, 0, "Low");
      alias(limits, 1, "High");
      TableAssemblyOperator operator = operator(
         TableAssemblyOperator.GREATER_EQUAL_JOIN, built.table, limits);
      TableAssemblyOperator.Operator second = operator(
         TableAssemblyOperator.LESS_EQUAL_JOIN, built.table, limits).getOperator(0);
      second.setRightAttribute(limits.getColumnSelection(false).getAttribute(1));
      operator.addOperator(second);
      RelationalJoinTableAssembly join = new RelationalJoinTableAssembly(
         built.ws, "J1", new TableAssembly[] { built.table, limits },
         new TableAssemblyOperator[] { operator });
      init(built, join);

      QueryNode plan = plan(built, join);

      assertEquals(List.of("T1.k \u2265 Limits.Low", "and T1.k \u2264 Limits.High"),
                   plan.getJoinCondition());
      // the classic relation still names the operators
      assertTrue(plan.getRelation().contains("_JOIN"), plan.getRelation());

      JsonNode json = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(plan));
      assertEquals(2, json.get("joinCondition").size());
      assertEquals(plan.getReason(), json.get("reason").asText());
      assertEquals(plan.getSuggestion(), json.get("suggestion").asText());
   }

   // criterion 3b
   @Test
   void everyOperatorHasItsSymbol() throws Exception {
      assertCondition(TableAssemblyOperator.INNER_JOIN, "T1.k = T2.k");
      assertCondition(TableAssemblyOperator.NOT_EQUAL_JOIN, "T1.k \u2260 T2.k");
      assertCondition(TableAssemblyOperator.GREATER_JOIN, "T1.k > T2.k");
      assertCondition(TableAssemblyOperator.LESS_JOIN, "T1.k < T2.k");
      assertCondition(TableAssemblyOperator.LEFT_JOIN, "T1.k = T2.k");
      assertCondition(TableAssemblyOperator.RIGHT_JOIN, "T1.k = T2.k");
      assertCondition(TableAssemblyOperator.FULL_JOIN, "T1.k = T2.k");
   }

   // criterion 3c
   @Test
   void crossJoinHasNoCondition() throws Exception {
      Built built = simple("postgresql");
      SQLBoundTableAssembly other =
         built.addTable("T2", "postgresql", integer("k"), integer("v"));
      TableAssemblyOperator operator = new TableAssemblyOperator();
      TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
      op.setOperation(TableAssemblyOperator.CROSS_JOIN);
      operator.addOperator(op);
      RelationalJoinTableAssembly join = new RelationalJoinTableAssembly(
         built.ws, "J1", new TableAssembly[] { built.table, other },
         new TableAssemblyOperator[] { operator });
      init(built, join);

      assertNull(plan(built, join).getJoinCondition());
   }

   // criterion 3d
   @Test
   void conditionOfThreeTablesListsEveryPair() throws Exception {
      Built built = simple("postgresql");
      SQLBoundTableAssembly second =
         built.addTable("T2", "postgresql", integer("k"), integer("w"));
      SQLBoundTableAssembly third =
         built.addTable("T3", "postgresql", integer("k"), integer("x"));
      RelationalJoinTableAssembly join = new RelationalJoinTableAssembly(
         built.ws, "J1", new TableAssembly[] { built.table, second, third },
         new TableAssemblyOperator[] {
            operator(TableAssemblyOperator.INNER_JOIN, built.table, second),
            operator(TableAssemblyOperator.LESS_JOIN, second, third) });
      init(built, join);

      QueryNode plan = plan(built, join);

      assertEquals("database", plan.getLocation());
      assertEquals(List.of("T1.k = T2.k", "and T2.k < T3.k"), plan.getJoinCondition());
      assertNull(plan.getReason());
   }

   // criterion 3b: the kind line of tables joined in different ways does not name the outer join
   @Test
   void outerPairOfAMixedJoinIsMarked() throws Exception {
      assertMixedCondition(TableAssemblyOperator.LEFT_JOIN, "T1.k *= T2.k");
      assertMixedCondition(TableAssemblyOperator.RIGHT_JOIN, "T1.k =* T2.k");
      assertMixedCondition(TableAssemblyOperator.FULL_JOIN, "T1.k *=* T2.k");
   }

   // criterion 1f: the server's row limit is not blamed on a table
   @Test
   void serverRowLimitIsNotSaidToBeTheTablesLimit() throws Exception {
      withServerRowLimit(() -> {
         Built built = simple("h2");
         TableAssembly join = built.join(
            "J1", TableAssemblyOperator.INNER_JOIN, built.table,
            built.addTable("T2", "h2", integer("k"), integer("v")));
         QueryNode plan = plan(built, join);

         assertEquals("The server limits the rows of joined tables, which the database cannot " +
                      "apply in a join.", plan.getReason());
         assertNull(plan.getSuggestion());

         built = simple("h2");
         plan = plan(built, built.mirror("M1", built.table));

         assertEquals("The server limits the rows of a query, which the database cannot apply " +
                      "here.", plan.getReason());
         assertNull(plan.getSuggestion());

         built = simple("h2");
         plan = plan(built, built.concatenate(
            "U1", TableAssemblyOperator.UNION, built.table,
            built.addTable("T2", "h2", integer("k"), integer("v"), string("name"))));

         assertEquals("The server limits the rows of a query, which the database cannot apply " +
                      "when it combines tables.", plan.getReason());
         assertNull(plan.getSuggestion());
      });
   }

   // criterion 1b: removing the limit of the table is not enough while the server has one
   @Test
   void noSuggestionWhileTheServerAlsoLimitsTheRows() throws Exception {
      withServerRowLimit(() -> {
         Built built = simple("h2");
         TableAssembly join = built.join(
            "J1", TableAssemblyOperator.INNER_JOIN, built.table,
            built.addTable("T2", "h2", integer("k"), integer("v")));
         built.table.setMaxRows(10);
         QueryNode plan = plan(built, join);

         assertEquals("T1 has a max-row limit, which the database cannot apply in a join.",
                      plan.getReason());
         assertNull(plan.getSuggestion());

         built = simple("h2");
         MirrorTableAssembly mirror = built.mirror("M1", built.table);
         built.table.setMaxRows(10);
         assertNull(plan(built, mirror).getSuggestion());

         built = simple("h2");
         TableAssembly union = built.concatenate(
            "U1", TableAssemblyOperator.UNION, built.table,
            built.addTable("T2", "h2", integer("k"), integer("v"), string("name")));
         built.table.setMaxRows(10);
         assertNull(plan(built, union).getSuggestion());
      });
   }

   // criterion 1b: "store it there" only if the other tables are in a database
   @Test
   void storingIsOnlySuggestedForADatabase() {
      EmbeddedTableAssembly limits = mock(EmbeddedTableAssembly.class);
      when(limits.getName()).thenReturn("Limits");
      TableAssembly other = mock(TableAssembly.class);
      when(other.getSource()).thenReturn("source");
      TableAssembly[] tables = { other, limits };

      for(Class<? extends AssetQuery> type : List.of(LMBoundQuery.class,
                                                     PhysicalBoundQuery.class))
      {
         AssetQuery[] queries = { mock(type), mock(EmbeddedQuery.class) };
         assertEquals("join.store",
                      MergeReason.ofSources(tables, queries, "join").suggestion());
      }

      for(Class<? extends AssetQuery> type : List.of(TabularBoundQuery.class, CubeQuery.class)) {
         AssetQuery[] queries = { mock(type), mock(EmbeddedQuery.class) };

         for(String operation : new String[] { "join", "concat" }) {
            MergeReason reason = MergeReason.ofSources(tables, queries, operation);
            assertEquals(operation + ".notInDatabase", reason.key());
            assertNull(reason.suggestion());
         }
      }
   }

   // criteria 4a, 4b, 4c: the details change neither the merge decision nor the plan content
   @Test
   void detailsDoNotChangeWhatTheQueryDecides() throws Exception {
      Built built = simple("h2");
      TableAssembly join = built.join("J1", TableAssemblyOperator.INNER_JOIN, built.table,
                                      built.embedded("E1"));
      AssetQuery query = built.queryOf(join);
      query.setLevel(0);
      QueryNode plan = query.getQueryPlan();
      boolean mergeable = query.isSourceMergeable();
      String content = content(plan);
      String xml = xml(plan);
      QueryNode same = (QueryNode) plan.clone();

      QueryPlanDetails.annotate(query, plan);

      assertNotNull(plan.getReason());
      assertEquals(mergeable, query.isSourceMergeable());
      assertEquals(content, content(plan));
      assertEquals(xml, xml(plan));
      assertEquals(same, plan);
   }

   private static void assertCondition(int operation, String expected) throws Exception {
      Built built = simple("postgresql");
      TableAssembly join = built.join(
         "J1", operation, built.table,
         built.addTable("T2", "postgresql", integer("k"), integer("v")));

      assertEquals(List.of(expected), plan(built, join).getJoinCondition());
   }

   private static void assertMixedCondition(int operation, String expected) throws Exception {
      Built built = simple("postgresql");
      SQLBoundTableAssembly second =
         built.addTable("T2", "postgresql", integer("k"), integer("w"));
      SQLBoundTableAssembly third =
         built.addTable("T3", "postgresql", integer("k"), integer("x"));
      RelationalJoinTableAssembly join = new RelationalJoinTableAssembly(
         built.ws, "J1", new TableAssembly[] { built.table, second, third },
         new TableAssemblyOperator[] {
            operator(operation, built.table, second),
            operator(TableAssemblyOperator.INNER_JOIN, second, third) });
      init(built, join);

      assertEquals(List.of(expected, "and T2.k = T3.k"), plan(built, join).getJoinCondition());
   }

   private static void withServerRowLimit(Executable test) throws Exception {
      String old = SreeEnv.getProperty("query.runtime.maxrow");
      SreeEnv.setProperty("query.runtime.maxrow", "1000");

      try {
         test.execute();
      }
      catch(Throwable ex) {
         throw ex instanceof Error ? (Error) ex : new AssertionError(ex);
      }
      finally {
         SreeEnv.setProperty("query.runtime.maxrow", old);
      }
   }

   private static TableAssemblyOperator operator(int operation, TableAssembly left,
                                                 TableAssembly right)
   {
      TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
      op.setOperation(operation);
      op.setLeftTable(left.getName());
      op.setRightTable(right.getName());
      op.setLeftAttribute(left.getColumnSelection(false).getAttribute(0));
      op.setRightAttribute(right.getColumnSelection(false).getAttribute(0));
      TableAssemblyOperator operator = new TableAssemblyOperator();
      operator.addOperator(op);
      return operator;
   }

   private static void alias(TableAssembly table, int index, String alias) {
      for(boolean pub : new boolean[] { false, true }) {
         ColumnSelection columns = table.getColumnSelection(pub);
         ((ColumnRef) columns.getAttribute(index)).setAlias(alias);
         table.setColumnSelection(columns, pub);
      }
   }

   private static void init(Built built, TableAssembly table) throws Exception {
      built.ws.addAssembly(table);
      table.update();
      AssetQuerySandbox box = new AssetQuerySandbox(built.ws);

      try {
         AssetEventUtil.initColumnSelection(box, table);
      }
      finally {
         box.dispose();
      }
   }

   private static QueryNode plan(Built built, TableAssembly table) throws Exception {
      AssetQuery query = built.queryOf(table);
      query.setLevel(0);
      QueryNode plan = query.getQueryPlan();
      QueryPlanDetails.annotate(query, plan);
      return plan;
   }

   private static String content(QueryNode node) {
      StringBuilder content = new StringBuilder();
      node.writeContent(content);
      return content.toString();
   }

   private static String xml(QueryNode node) {
      StringWriter xml = new StringWriter();

      try(PrintWriter writer = new PrintWriter(xml)) {
         node.writeXML(writer);
      }

      return xml.toString();
   }

   private static QueryNode child(QueryNode node, int index) {
      return node.getNodes()[index];
   }

   private static String getString(String key) {
      return Catalog.getCatalog().getString(key);
   }
}
