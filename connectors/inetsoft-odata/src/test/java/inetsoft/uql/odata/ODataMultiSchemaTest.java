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

import inetsoft.uql.schema.XSchema;
import inetsoft.uql.tabular.TabularColumn;
import inetsoft.uql.tabular.TabularDatasetRef;
import inetsoft.uql.tabular.TabularDatasetSchema;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82631: a service whose entity types and {@code EntityContainer} live in different
 * {@code <Schema>} elements (the public Northwind service) must still list its entity sets.
 */
class ODataMultiSchemaTest {

   private Document document(String resource) throws Exception {
      try(InputStream in = getClass().getResourceAsStream(resource)) {
         return Tool.parseXML(in);
      }
   }

   @Test
   void entitySetsAreFoundWhenTheContainerIsInASecondSchema() throws Exception {
      Node schema = ODataRuntime.getSchemaNode(document("catalogMultiSchema.metadata.xml"));

      ODataCatalogSnapshot snapshot = ODataCatalog.parse(schema);

      List<String> ids = snapshot.catalog().datasets().stream().map(TabularDatasetRef::id).toList();
      assertEquals(List.of("Categories", "Products"), ids);

      TabularDatasetSchema products = snapshot.schemasByEntitySet().get("Products");
      assertNotNull(products);
      assertEquals(new TabularColumn("ProductID", XSchema.LONG), products.columns().get(0));
      assertEquals(List.of("ProductID"), products.keyColumns());
   }

   @Test
   void theFirstSchemaAloneListsNothing() throws Exception {
      // The defect: getSchemaNode used to return only this element, which holds no EntityContainer.
      Document doc = document("catalogMultiSchema.metadata.xml");
      Node dataServices = Tool.getChildNodeByTagName(
         doc.getElementsByTagName("edmx:Edmx").item(0), "edmx:DataServices");

      Node firstOnly = Tool.getChildNodeByTagName(dataServices, "Schema");

      assertTrue(ODataCatalog.parse(firstOnly).catalog().datasets().isEmpty());
   }

   @Test
   void relationshipsDeclaredAcrossSchemasAreKept() throws Exception {
      Node schema = ODataRuntime.getSchemaNode(document("catalogMultiSchema.metadata.xml"));

      assertFalse(ODataCatalog.parse(schema).catalog().relationships().isEmpty());
   }

   @Test
   void entityTypeOfAnEntitySetResolvesAcrossSchemas() throws Exception {
      Node schema = ODataRuntime.getSchemaNode(document("catalogMultiSchema.metadata.xml"));

      assertEquals("NorthwindModel.Product", ODataRuntime.getEntityType(schema, "Products"));
   }

   @Test
   void mergedSchemaKeepsTheFirstSchemasNamespace() throws Exception {
      Node schema = ODataRuntime.getSchemaNode(document("catalogMultiSchema.metadata.xml"));

      assertEquals("Schema", ((Element) schema).getTagName());
      assertEquals("NorthwindModel", Tool.getAttribute((Element) schema, "Namespace"));
   }

   @Test
   void aSingleSchemaDocumentReturnsThatSchemaItself() throws Exception {
      Document doc = document("catalog.metadata.xml");
      NodeList edmx = doc.getElementsByTagName("edmx:Edmx");
      Node dataServices = Tool.getChildNodeByTagName(edmx.item(0), "edmx:DataServices");

      assertSame(Tool.getChildNodeByTagName(dataServices, "Schema"), ODataRuntime.getSchemaNode(doc));
   }

   @Test
   void aDocumentWithoutDataServicesHasNoSchema() throws Exception {
      Document doc = Tool.parseXML(new java.io.ByteArrayInputStream(
         "<edmx:Edmx xmlns:edmx=\"http://docs.oasis-open.org/odata/ns/edmx\"/>".getBytes()));

      assertNull(ODataRuntime.getSchemaNode(doc));
   }
}
