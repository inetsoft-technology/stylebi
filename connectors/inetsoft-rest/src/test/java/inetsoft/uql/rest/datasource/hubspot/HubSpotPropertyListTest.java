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
package inetsoft.uql.rest.datasource.hubspot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.*;
import inetsoft.uql.rest.json.SuffixTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.InputStream;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * HubSpot's v1/v2 APIs take several property names only as a repeated query parameter. A comma
 * list in one parameter is read as the name of one unknown property, so every record comes back
 * with no properties and no error (Bug #84261).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, EndpointsTestConfig.class,
               SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
class HubSpotPropertyListTest {
   @Test
   void ticketAndDealPropertyListsAreSentAsRepeatedParameters() throws Exception {
      assertEquals(
         "/crm-objects/v1/objects/tickets/paged?properties=subject&properties=hs_pipeline_stage",
         build("Tickets", "Properties", "subject, hs_pipeline_stage"));
      assertEquals("/deals/v1/deal/paged?properties=dealname&properties=amount",
                   build("Deals", "Properties", "dealname,amount"));
   }

   @Test
   void singlePropertyIsSentOnce() throws Exception {
      assertEquals("/crm-objects/v1/objects/tickets/paged?properties=subject",
                   build("Tickets", "Properties", "subject"));
   }

   @Test
   void everyPropertyNameParameterTakesAList() throws Exception {
      Map<String, Integer> checked = new TreeMap<>();
      List<String> problems = new ArrayList<>();

      for(JsonNode endpoint : loadEndpoints()) {
         String name = endpoint.path("name").asText();
         String suffix = endpoint.path("suffix").asText();

         for(Map.Entry<String, String> parameter : PROPERTY_PARAMETERS.entrySet()) {
            String key = parameter.getKey();
            String variable = parameter.getValue();

            // a parameter with a fixed list of choices does not take property names
            if(!suffix.matches(".*[?&]" + key + "=\\{" + variable + "\\?(,[^}|]*)?}.*")) {
               continue;
            }

            checked.merge(key, 1, Integer::sum);
            String built = build(endpoint, variable, "one,two");

            if(!built.contains(key + "=one&" + key + "=two")) {
               problems.add(name + ": " + built);
            }
         }
      }

      assertEquals(Collections.emptyList(), problems);
      assertEquals(Map.of("properties", 9, "property", 12, "propertiesWithHistory", 4), checked);
   }

   @Test
   void everyPageOfAQueryReturnsAllListedProperties() {
      // HubSpot answers an unknown property name, such as "subject,hs_pipeline_stage", with an
      // empty properties object
      ScriptedHttpHandler http = new ScriptedHttpHandler()
         .on(url -> url.contains("properties=subject&properties=hs_pipeline_stage"),
             "{\"objects\":[{\"objectId\":1,\"properties\":{\"subject\":{\"value\":\"A\"}," +
                "\"hs_pipeline_stage\":{\"value\":\"2\"}}}],\"hasMore\":true,\"offset\":77}",
             "{\"objects\":[{\"objectId\":2,\"properties\":{\"subject\":{\"value\":\"B\"}," +
                "\"hs_pipeline_stage\":{\"value\":\"4\"}}}],\"hasMore\":false,\"offset\":78}")
         .on(url -> true,
             "{\"objects\":[{\"objectId\":1,\"properties\":{}}],\"hasMore\":false,\"offset\":78}");
      HubSpotDataSource dataSource = new HubSpotDataSource();
      dataSource.setAccessToken("token");
      HubSpotQuery query = ReplaySupport.query(
         dataSource, new HubSpotQuery(), "Tickets", "$.objects",
         Map.of("Properties", "subject,hs_pipeline_stage"));

      List<Map<String, Object>> rows = ReplaySupport.run(query, http);

      assertEquals(2, rows.size(), rows + " " + http.requests());
      assertEquals(List.of("A", "B"), ReplaySupport.column(rows, "properties.subject.value"));
      assertEquals(List.of("2", "4"),
                   ReplaySupport.column(rows, "properties.hs_pipeline_stage.value"));
      assertTrue(http.requests().get(1).contains("offset=77"), http.requests().toString());
   }

   private static String build(String endpoint, String variable, String value) throws Exception {
      for(JsonNode node : loadEndpoints()) {
         if(endpoint.equals(node.path("name").asText())) {
            return build(node, variable, value);
         }
      }

      return fail("endpoint not found: " + endpoint);
   }

   private static String build(JsonNode endpoint, String variable, String value) {
      SuffixTemplate template = new SuffixTemplate(endpoint.path("suffix").asText());
      template.getPath().stream()
         .filter(part -> part.isVariable() && part.isRequired())
         .forEach(part -> template.setVariable(part.getValue(), "1"));
      template.getQuery().values().stream()
         .filter(part -> part.isVariable() && part.isRequired())
         .forEach(part -> template.setVariable(part.getValue(), "1"));
      template.setVariable(variable, value);
      return template.build();
   }

   private static JsonNode loadEndpoints() throws Exception {
      try(InputStream in = HubSpotQuery.class.getResourceAsStream("endpoints.json")) {
         return new ObjectMapper().readTree(in).get("endpoints");
      }
   }

   private static final Map<String, String> PROPERTY_PARAMETERS = Map.of(
      "properties", "Properties",
      "property", "Property",
      "propertiesWithHistory", "Properties With History");
}
