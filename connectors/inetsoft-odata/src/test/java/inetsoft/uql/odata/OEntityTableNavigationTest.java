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
package inetsoft.uql.odata;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.tabular.TabularColumn;
import inetsoft.uql.tabular.TabularDatasetSchema;
import org.apache.olingo.client.api.ODataClient;
import org.apache.olingo.client.api.domain.ClientEntitySet;
import org.apache.olingo.client.core.ODataClientFactory;
import org.apache.olingo.commons.api.format.ContentType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82629: a response read with {@code odata.metadata=full} carries an expanded navigation
 * property as a navigation link with its content inline. A one-to-many navigation became one row
 * per related entity whatever {@code expanded} said, and the extra rows did not carry the
 * one-to-one entity expanded with it. Without {@code expanded} the related entities are one JSON
 * text cell and the entity keeps one row; with it each related entity is a row, and every row
 * carries the parent's own and its one-to-one fields.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
class OEntityTableNavigationTest {
   private static final ObjectMapper MAPPER = new ObjectMapper();

   private static final String SUPPLIER =
      "\"Supplier@odata.navigationLink\":\"Products(1)/Supplier\"," +
      "\"Supplier\":{\"ID\":0,\"Name\":\"Exotic Liquids\",\"Address\":{\"City\":\"Sammamish\"}}";

   private static final String CATEGORIES =
      "\"Categories@odata.navigationLink\":\"Products(1)/Categories\"," +
      "\"Categories\":[{\"ID\":0,\"Name\":\"Food\"},{\"ID\":1,\"Name\":\"Beverages\"}]";

   private static ClientEntitySet entitySet(String entities) throws Exception {
      String json = "{\"@odata.context\":\"http://localhost/svc/$metadata#Products\"," +
         "\"value\":[" + entities + "]}";
      ODataClient client = ODataClientFactory.getClient();
      return client.getBinder().getODataEntitySet(client.getDeserializer(ContentType.JSON)
         .toEntitySet(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))));
   }

   private static OEntityTable table(String entities, boolean expanded) throws Exception {
      ODataQuery query = new ODataQuery();
      query.setExpanded(expanded);
      return new OEntityTable(entitySet(entities), query);
   }

   private static List<String> names(OEntityTable table) {
      List<String> names = new ArrayList<>();

      for(int i = 0; i < table.getColCount(); i++) {
         names.add(table.getName(i));
      }

      return names;
   }

   private static List<Object> column(OEntityTable table, String name) {
      int col = names(table).indexOf(name);
      assertTrue(col >= 0, "no column " + name + " in " + names(table));
      List<Object> values = new ArrayList<>();
      table.rewind();

      while(table.next()) {
         values.add(table.getObject(col));
      }

      return values;
   }

   private static String product(String id, String name, String... navigations) {
      return "{\"ID\":" + id + ",\"Name\":\"" + name + "\"" +
         (navigations.length == 0 ? "" : "," + String.join(",", navigations)) + "}";
   }

   @Test
   void setWithoutExpandedKeepsOneRowAndAJsonTextCell() throws Exception {
      OEntityTable table = table(product("1", "Milk", CATEGORIES) + "," +
                                 product("2", "Bread", CATEGORIES), false);

      assertEquals(List.of("ID", "Name", "Categories"), names(table));
      assertEquals(List.of("Milk", "Bread"), column(table, "Name"));
      assertEquals(String.class, table.getType(2));

      for(Object cell : column(table, "Categories")) {
         JsonNode json = MAPPER.readTree((String) cell);
         assertEquals(2, json.size());
         assertEquals("Beverages", json.get(1).get("Name").asText());
      }
   }

   @Test
   void setWithExpandedBecomesOneRowPerRelatedEntity() throws Exception {
      OEntityTable table = table(product("1", "Milk", CATEGORIES) + "," +
                                 product("2", "Bread"), true);

      assertEquals(List.of("Milk", "Milk", "Bread"), column(table, "Name"));
      assertEquals(Arrays.asList("Food", "Beverages", null),
                   column(table, "Categories.Name").stream()
                      .map(v -> v == null || "".equals(v) ? null : v).toList());
   }

   @Test
   void entityAndSetWithoutExpandedBothStayOnTheOneRow() throws Exception {
      OEntityTable table = table(product("1", "Milk", SUPPLIER, CATEGORIES), false);

      assertEquals(List.of("Milk"), column(table, "Name"));
      assertEquals(List.of("Exotic Liquids"), column(table, "Supplier.Name"));
      assertEquals(List.of("Sammamish"), column(table, "Supplier.Address.City"));
      assertEquals(2, MAPPER.readTree((String) column(table, "Categories").get(0)).size());
   }

   @Test
   void everyExpandedRowCarriesTheParentAndTheOneToOneFields() throws Exception {
      // the link order must not matter: entity first, then set, and the reverse
      for(String[] links : new String[][] { { SUPPLIER, CATEGORIES }, { CATEGORIES, SUPPLIER } }) {
         OEntityTable table = table(product("1", "Milk", links), true);

         assertEquals(List.of("Milk", "Milk"), column(table, "Name"));
         assertEquals(List.of(1, 1), column(table, "ID"));
         assertEquals(List.of("Exotic Liquids", "Exotic Liquids"), column(table, "Supplier.Name"));
         assertEquals(List.of("Sammamish", "Sammamish"),
                      column(table, "Supplier.Address.City"));
         assertEquals(List.of("Food", "Beverages"), column(table, "Categories.Name"));
      }
   }

   @Test
   void emptySetIsAnEmptyJsonArrayWithoutExpandedAndAddsNoRowsWithIt() throws Exception {
      String empty = "\"Categories@odata.navigationLink\":\"x\",\"Categories\":[]";
      OEntityTable table = table(product("1", "Milk", empty), false);
      assertEquals(List.of("[]"), column(table, "Categories"));

      table = table(product("1", "Milk", SUPPLIER, empty), true);
      assertEquals(List.of("Milk"), column(table, "Name"));
      assertEquals(List.of("Exotic Liquids"), column(table, "Supplier.Name"));
   }

   @Test
   void nullPropertyOfARelatedEntityStillGivesValidJson() throws Exception {
      String set = "\"Categories@odata.navigationLink\":\"x\"," +
         "\"Categories\":[{\"ID\":0,\"Gone\":null,\"Name\":\"Fo\\\"od\"},{\"Gone\":null}]";
      OEntityTable table = table(product("1", "Milk", set), false);

      JsonNode json = MAPPER.readTree((String) column(table, "Categories").get(0));
      assertEquals(2, json.size());
      assertTrue(json.get(0).get("Gone").isNull());
      assertEquals("Fo\"od", json.get(0).get("Name").asText());
      assertEquals("0", json.get(0).get("ID").asText());
   }

   @Test
   void complexAndCollectionPropertiesOfARelatedEntityGiveValidJson() throws Exception {
      String set = "\"Categories@odata.navigationLink\":\"x\",\"Categories\":[{\"ID\":0," +
         "\"Address\":{\"City\":\"Sam\\\"mamish\",\"Zip\":null,\"Geo\":{\"Lat\":1,\"Alt\":null}}," +
         "\"Tags\":[\"a\",\"b\\\\c\"]," +
         "\"Phones\":[{\"N\":\"1\",\"Ext\":null},{\"N\":\"2\"}]," +
         "\"Empty\":[]}]";
      OEntityTable table = table(product("1", "Milk", set), false);

      JsonNode category = MAPPER.readTree((String) column(table, "Categories").get(0)).get(0);
      JsonNode address = category.get("Address");
      assertEquals("Sam\"mamish", address.get("City").asText());
      assertTrue(address.get("Zip").isNull());
      assertEquals("1", address.get("Geo").get("Lat").asText());
      assertTrue(address.get("Geo").get("Alt").isNull());
      assertEquals("b\\c", category.get("Tags").get(1).asText());
      assertEquals(2, category.get("Phones").size());
      assertTrue(category.get("Phones").get(0).get("Ext").isNull());
      assertEquals("2", category.get("Phones").get(1).get("N").asText());
      assertEquals(0, category.get("Empty").size());
   }

   @Test
   void nullChildAsTheLastAndOnlyPropertyStillGivesValidJson() throws Exception {
      String set = "\"Categories@odata.navigationLink\":\"x\",\"Categories\":[" +
         "{\"Address\":{\"Zip\":null}},{\"Tags\":[]},{\"Gone\":null}]";
      OEntityTable table = table(product("1", "Milk", set), false);

      JsonNode json = MAPPER.readTree((String) column(table, "Categories").get(0));
      assertEquals(3, json.size());
      assertTrue(json.get(0).get("Address").get("Zip").isNull());
      assertEquals(0, json.get(1).get("Tags").size());
   }

   @Test
   void nullInlineEntityAddsNothing() throws Exception {
      String nul = "\"Supplier@odata.navigationLink\":\"x\",\"Supplier\":null";
      OEntityTable table = table(product("1", "Milk", nul, CATEGORIES), true);

      assertEquals(List.of("Milk", "Milk"), column(table, "Name"));
      assertEquals(List.of("Food", "Beverages"), column(table, "Categories.Name"));
   }

   @Test
   void entityInsideEachRelatedEntityIsSharedOnItsRowOnly() throws Exception {
      String set = "\"Categories@odata.navigationLink\":\"x\",\"Categories\":[" +
         "{\"ID\":0,\"Name\":\"Food\",\"Parent@odata.navigationLink\":\"x\"," +
         "\"Parent\":{\"Name\":\"Root\"}}," +
         "{\"ID\":1,\"Name\":\"Beverages\",\"Parent@odata.navigationLink\":\"x\"," +
         "\"Parent\":{\"Name\":\"Drinks\"}}]";
      OEntityTable table = table(product("1", "Milk", SUPPLIER, set), true);

      assertEquals(List.of("Food", "Beverages"), column(table, "Categories.Name"));
      assertEquals(List.of("Root", "Drinks"), column(table, "Categories.Parent.Name"));
      assertEquals(List.of("Exotic Liquids", "Exotic Liquids"), column(table, "Supplier.Name"));
   }

   @Test
   void twoSetsWithExpandedShareRowsAndWithoutAreTwoCells() throws Exception {
      String tags = "\"Tags@odata.navigationLink\":\"x\",\"Tags\":[{\"Label\":\"a\"}]";
      OEntityTable table = table(product("1", "Milk", SUPPLIER, CATEGORIES, tags), true);

      assertEquals(List.of("Milk", "Milk"), column(table, "Name"));
      assertEquals(List.of("Exotic Liquids", "Exotic Liquids"), column(table, "Supplier.Name"));
      assertEquals(List.of("Food", "Beverages"), column(table, "Categories.Name"));
      assertEquals("a", column(table, "Tags.Label").get(0));

      table = table(product("1", "Milk", SUPPLIER, CATEGORIES, tags), false);
      assertEquals(List.of("Milk"), column(table, "Name"));
      assertEquals(1, MAPPER.readTree((String) column(table, "Tags").get(0)).size());
      assertEquals(2, MAPPER.readTree((String) column(table, "Categories").get(0)).size());
   }

   @Test
   void typedQueryKeepsTheJsonColumnAndAddsNoNavigationLeafColumns() throws Exception {
      TabularDatasetSchema schema = new TabularDatasetSchema(
         "Products",
         List.of(new TabularColumn("ID", XSchema.LONG), new TabularColumn("Name", XSchema.STRING)),
         List.of(), Map.of("entity", "Products", "typedBy", "metadata"));
      ODataQuery query = new ODataQuery();
      OEntityTable table =
         new OEntityTable(entitySet(product("1", "Milk", SUPPLIER, CATEGORIES)), query, schema);

      assertEquals(List.of("ID", "Name", "Supplier.ID", "Supplier.Name", "Supplier.Address.City",
                           "Categories"),
                   names(table));
      assertEquals(2, MAPPER.readTree((String) column(table, "Categories").get(0)).size());
   }
}
