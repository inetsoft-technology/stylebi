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
package inetsoft.uql.rest.datasource.hubspot;

import inetsoft.test.*;
import inetsoft.uql.rest.pagination.PaginationSpec;
import inetsoft.uql.rest.pagination.PaginationType;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The v1 contact list endpoints answer with a server-issued {@code offset} cursor and a
 * {@code has-more} flag. The query has to send the cursor of the previous reply back, not the
 * number of records read so far, otherwise every list is returned again and again.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, EndpointsTestConfig.class,
               SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
class HubSpotListsPagingTest {
   private static final String[] LISTS_ENDPOINTS = {
      "Contact lists", "Static Contact Lists", "Dynamic Contact Lists (Active Lists)" };

   @ParameterizedTest(name = "{0}")
   @ValueSource(strings = { "Contact lists", "Static Contact Lists",
                            "Dynamic Contact Lists (Active Lists)" })
   void listsAreReadOnceEachWithTheCursorOfThePreviousReply(String endpoint) {
      // the cursors are neither list ids nor record counts, so echoing anything else fails
      ScriptedHttpHandler http = new ScriptedHttpHandler().on(
         url -> true,
         "{\"lists\":[{\"listId\":10},{\"listId\":11}],\"has-more\":true,\"offset\":18}",
         "{\"lists\":[{\"listId\":12}],\"has-more\":false,\"offset\":30}");
      HubSpotDataSource dataSource = new HubSpotDataSource();
      dataSource.setAccessToken("token");
      HubSpotQuery query = ReplaySupport.query(
         dataSource, new HubSpotQuery(), endpoint, "$.lists", Map.of());

      List<Map<String, Object>> rows = ReplaySupport.run(query, http);

      assertEquals(3, rows.size(), rows.toString());
      assertEquals(List.of("10", "11", "12"),
                   ReplaySupport.column(rows, "listId").stream().map(String::valueOf)
                      .map(s -> s.replace(".0", "")).toList());
      List<String> requests = http.requests();
      assertEquals(2, requests.size(), requests.toString());
      assertFalse(requests.get(0).contains("offset="), requests.get(0));
      assertTrue(requests.get(0).contains("count=100"), requests.get(0));
      assertTrue(requests.get(1).contains("offset=18"), requests.get(1));
      assertTrue(requests.get(1).contains("count=100"), requests.get(1));
   }

   @Test
   void aListsQuerySavedWithOffsetPagingIsReadWithIterationPaging() throws Exception {
      for(String endpoint : LISTS_ENDPOINTS) {
         HubSpotQuery saved = query(endpoint);
         saved.getPaginationSpec().setType(PaginationType.OFFSET);

         PaginationSpec spec = reload(saved).getPaginationSpec();

         assertEquals(PaginationType.ITERATION, spec.getType(), endpoint);
         assertEquals("$.has-more", spec.getHasNextParam().getValue(), endpoint);
         assertEquals("$.offset", spec.getPageOffsetParamToRead().getValue(), endpoint);
         assertEquals("offset", spec.getPageOffsetParamToWrite().getValue(), endpoint);
         assertEquals("count", spec.getMaxResultsPerPageParam().getValue(), endpoint);
         assertEquals(100, spec.getMaxResultsPerPage(), endpoint);
      }
   }

   @Test
   void aSavedQueryWithoutPaginationSettingsIsGivenThem() throws Exception {
      String xml = write(query("Contact lists")).replaceAll(
         "(?s)<paginationSpec>.*?</paginationSpec>", "");
      assertFalse(xml.contains("paginationSpec"), xml);

      PaginationSpec spec = parse(xml).getPaginationSpec();

      assertEquals(PaginationType.ITERATION, spec.getType());
      assertEquals("$.offset", spec.getPageOffsetParamToRead().getValue());
   }

   @Test
   void otherOffsetEndpointsStayOnOffsetPaging() throws Exception {
      HubSpotQuery saved = query("Search Contacts");
      saved.getPaginationSpec().setType(PaginationType.NONE);

      PaginationSpec spec = reload(saved).getPaginationSpec();

      assertEquals(PaginationType.OFFSET, spec.getType());
      assertEquals("offset", spec.getOffsetParam().getValue());
      assertEquals("count", spec.getMaxResultsPerPageParam().getValue());
      assertEquals(100, spec.getMaxResultsPerPage());
      assertEquals("$.contacts.length()", spec.getRecordCountPath());
   }

   @Test
   void aCustomQueryKeepsItsOwnPaginationSettings() throws Exception {
      HubSpotQuery saved = query("Contact lists");
      saved.setEndpoint("CUSTOM");
      saved.getPaginationSpec().setType(PaginationType.OFFSET);

      PaginationSpec spec = reload(saved).getPaginationSpec();

      assertEquals(PaginationType.OFFSET, spec.getType());
   }

   @Test
   void anUnknownOrMissingEndpointKeepsTheStoredPagination() throws Exception {
      HubSpotQuery saved = query("Contact lists");
      saved.getPaginationSpec().setType(PaginationType.OFFSET);
      String xml = write(saved);

      String unknown = xml.replace("Contact lists", "No Such Endpoint");
      assertNotEquals(xml, unknown);
      assertEquals(PaginationType.OFFSET, parse(unknown).getPaginationSpec().getType());

      String missing = xml.replaceAll("(?s)<endpoint>.*?</endpoint>", "");
      assertNotEquals(xml, missing);
      assertEquals(PaginationType.OFFSET, parse(missing).getPaginationSpec().getType());
   }

   private static HubSpotQuery query(String endpoint) {
      HubSpotDataSource dataSource = new HubSpotDataSource();
      dataSource.setAccessToken("token");
      HubSpotQuery query = new HubSpotQuery();
      query.setDataSource(dataSource);
      query.setEndpoint(endpoint);
      return query;
   }

   private static String write(HubSpotQuery query) {
      StringWriter xml = new StringWriter();
      PrintWriter writer = new PrintWriter(xml);
      query.writeXML(writer);
      writer.flush();
      return xml.toString();
   }

   private static HubSpotQuery parse(String xml) throws Exception {
      Document doc = Tool.parseXML(new StringReader(xml));
      HubSpotQuery loaded = new HubSpotQuery();
      loaded.parseXML(doc.getDocumentElement());
      return loaded;
   }

   private static HubSpotQuery reload(HubSpotQuery query) throws Exception {
      return parse(write(query));
   }
}
