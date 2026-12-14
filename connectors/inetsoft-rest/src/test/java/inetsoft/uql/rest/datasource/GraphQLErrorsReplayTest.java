/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.uql.rest.datasource;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.EndpointsTestConfig;
import inetsoft.test.ReplaySupport;
import inetsoft.test.ScriptedHttpHandler;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XTableNode;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.rest.datasource.graphql.GraphQLDataSource;
import inetsoft.uql.rest.datasource.graphql.GraphQLQuery;
import inetsoft.util.CoreTool;
import inetsoft.util.UserMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A GraphQL server reports a failed or partly denied query in the {@code errors} member of an
 * HTTP 200 answer. These tests run queries through the real runtime with scripted answers and
 * check what the user is told.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, EndpointsTestConfig.class,
               SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
class GraphQLErrorsReplayTest {
   @BeforeEach
   void clearMessages() {
      CoreTool.getUserMessage();
   }

   @Test
   void anAnswerWithErrorsAndNoDataIsRefusedWithTheServersMessage() {
      Result r = run(query(), "{\"errors\":[{\"message\":\"Field 'metafield' is missing required "
         + "arguments: key\",\"locations\":[{\"line\":1,\"column\":9}]}]}");

      assertTrue(r.rows.isEmpty(), r.rows.toString());
      assertNotNull(r.message);
      assertTrue(r.text().contains("Field 'metafield' is missing required arguments: key"), r.text());
      assertNoJsonPathInternals(r.text());
   }

   @Test
   void aNullRootFieldWithErrorsIsRefusedWithTheServersMessage() {
      Result r = run(query(), "{\"data\":{\"orders\":null},\"errors\":[{\"message\":\"Access "
         + "denied for orders field\",\"path\":[\"orders\"]}]}");

      assertTrue(r.rows.isEmpty(), r.rows.toString());
      assertTrue(r.text().contains("Access denied for orders field"), r.text());
      assertTrue(r.text().contains("at orders"), r.text());
      assertNoJsonPathInternals(r.text());
   }

   @Test
   void aDeniedNestedFieldLoadsTheRowsAndWarnsNamingTheField() {
      Result r = run(query(), "{\"data\":{\"orders\":{\"edges\":[{\"node\":{\"id\":1,"
         + "\"staffMember\":null}},{\"node\":{\"id\":2,\"staffMember\":null}}]}},"
         + "\"errors\":[{\"message\":\"Access denied for staffMember field\",\"path\":[\"orders\","
         + "\"edges\",0,\"node\",\"staffMember\"],\"extensions\":{\"code\":\"ACCESS_DENIED\"}}]}");

      assertEquals(2, r.rows.size(), r.rows.toString());
      assertNotNull(r.message);
      // error level: a result that came with an error message is not cached, so a repeated
      // preview runs the query again and the message is raised again
      assertEquals(ConfirmException.ERROR, r.message.getLevel());
      assertTrue(r.text().contains("Access denied for staffMember field"), r.text());
      assertTrue(r.text().contains("staffMember"), r.text());
   }

   @Test
   void errorsBesideDataTheQueryCanUseNeverRefuseTheLoad() {
      Result r = run(query(), "{\"data\":{\"orders\":{\"edges\":[{\"node\":{\"id\":7}}]}},"
         + "\"errors\":[{\"message\":\"deprecated field used\"}]}");

      assertEquals(List.of(7), ReplaySupport.column(r.rows, "id"), r.rows.toString());
      assertTrue(r.text().contains("deprecated field used"), r.text());
   }

   @Test
   void aPathIntoTheDeniedPartRefusesWithTheServersMessageNotThePathError() {
      GraphQLQuery q = query();
      q.setJsonPath("$.data.locations.edges[*].node");

      Result r = run(q, "{\"data\":{\"orders\":{\"edges\":[{\"node\":{\"id\":1}}]},"
         + "\"locations\":null},\"errors\":[{\"message\":\"Access denied for locations field\"}]}");

      assertTrue(r.rows.isEmpty(), r.rows.toString());
      assertTrue(r.text().contains("Access denied for locations field"), r.text());
      assertNoJsonPathInternals(r.text());
   }

   @Test
   void anAnswerWithoutErrorsBehavesAsBefore() {
      Result r = run(query(), "{\"data\":{\"orders\":{\"edges\":[{\"node\":{\"id\":3}}]}}}");

      assertEquals(List.of(3), ReplaySupport.column(r.rows, "id"), r.rows.toString());
      assertNull(r.message);
   }

   @Test
   void anEmptyResultWithoutErrorsIsNotAFailure() {
      Result r = run(query(), "{\"data\":{\"orders\":{\"edges\":[]}}}");

      assertTrue(r.rows.isEmpty(), r.rows.toString());
      assertNull(r.message);
   }

   @Test
   void aPagedQueryWarnsOnceForErrorsRepeatedOnEveryPage() {
      String error = ",\"errors\":[{\"message\":\"Access denied for staffMember field\"}]";
      ScriptedHttpHandler http = new ScriptedHttpHandler().on("graphql.test",
         page(1, "c1", error), page(2, "c2", error), page(3, "c2", error));

      Result r = run(cursorQuery(), http);

      assertEquals(List.of(1, 2, 3), ReplaySupport.column(r.rows, "id"), r.rows.toString());
      assertEquals(1, count(r.text(), "Access denied for staffMember field"), r.text());
   }

   @Test
   void anErrorsOnlyLaterPageFailsInsteadOfTruncatingTheTable() {
      ScriptedHttpHandler http = new ScriptedHttpHandler().on("graphql.test",
         page(1, "c1", ""),
         "{\"errors\":[{\"message\":\"Throttled\",\"extensions\":{\"code\":\"THROTTLED\"}}]}");

      Result r = run(cursorQuery(), http);

      assertNotNull(r.message);
      assertTrue(r.text().contains("Throttled"), r.text());
      assertNoJsonPathInternals(r.text());
   }

   @Test
   void manyDistinctErrorsAreCapped() {
      StringBuilder errors = new StringBuilder();

      for(int i = 0; i < 50; i++) {
         errors.append(i > 0 ? "," : "").append("{\"message\":\"error number ").append(i)
            .append("\"}");
      }

      Result r = run(query(), "{\"errors\":[" + errors + "]}");

      assertTrue(r.text().contains("error number 0"), r.text());
      assertFalse(r.text().contains("error number 49"), r.text());
      assertTrue(r.text().contains("more)"), r.text());
   }

   private static void assertNoJsonPathInternals(String text) {
      assertFalse(text.contains("in path $"), text);
      assertFalse(text.contains("JacksonJsonProvider"), text);
      assertFalse(text.contains("Missing property"), text);
   }

   private static int count(String text, String part) {
      int n = 0;

      for(int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + part.length())) {
         n++;
      }

      return n;
   }

   private static String page(int id, String cursor, String errors) {
      return "{\"data\":{\"endCursor\":\"" + cursor + "\",\"items\":[{\"id\":" + id + "}]}"
         + errors + "}";
   }

   private static GraphQLQuery query() {
      GraphQLDataSource dataSource = new GraphQLDataSource();
      dataSource.setURL("https://graphql.test/api");
      GraphQLQuery query = new GraphQLQuery();
      query.setDataSource(dataSource);
      query.setQueryString("{ orders { edges { node { id } } } }");
      query.setVariables("{}");
      query.setJsonPath("$.data.orders.edges[*].node");
      query.setRequestType("POST");
      return query;
   }

   private static GraphQLQuery cursorQuery() {
      GraphQLQuery query = query();
      query.setQueryString("query($cursor:String){ items(after:$cursor){ id } }");
      query.setJsonPath("$.data.items");
      query.setUsePagination(true);
      query.setCursorPagination(true);
      query.setPaginationVariable("cursor");
      query.setPaginationCountPath("$.data.endCursor");
      return query;
   }

   private static Result run(GraphQLQuery query, String answer) {
      return run(query, new ScriptedHttpHandler().on("graphql.test", answer));
   }

   private static Result run(GraphQLQuery query, ScriptedHttpHandler http) {
      XTableNode table = new ScriptedHttpHandler.GraphQLReplayRuntime(http)
         .runQuery(query, new VariableTable());
      http.assertNoFailures();
      Result r = new Result();
      r.rows = table == null ? List.of() : ReplaySupport.rows(table);
      r.message = CoreTool.getUserMessage();
      return r;
   }

   private static final class Result {
      String text() {
         return message == null ? "" : message.getMessage();
      }

      List<Map<String, Object>> rows;
      UserMessage message;
   }
}
