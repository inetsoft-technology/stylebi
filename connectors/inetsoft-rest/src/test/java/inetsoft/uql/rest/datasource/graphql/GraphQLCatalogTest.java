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
package inetsoft.uql.rest.datasource.graphql;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.tabular.*;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure-parsing tests -- no HTTP, no Spring. {@link GraphQLCatalog} takes the {@code __schema} node
 * exactly as {@link GraphQLIntrospectionClient#introspect} would hand it over. See
 * {@code GraphQLRuntimeCatalogTest} for the WireMock-backed cases that need a real round trip
 * (introspection failure modes, the {@code addParams} non-interference checks, and G17 through the
 * real {@link TabularCatalogService}).
 */
class GraphQLCatalogTest {

   private JsonNode schemaRoot(String resource) throws Exception {
      try(InputStream in = getClass().getResourceAsStream(resource)) {
         assertNotNull(in, "missing test resource " + resource);
         JsonNode root = new ObjectMapper().readTree(in);
         return root.path("data").path("__schema");
      }
   }

   // ===================================================================================
   // Enumeration and dataset inclusion/exclusion -- G2, G3
   // ===================================================================================

   @Test
   void listDatasetsIncludesConnectionsAndPlainListsExcludesLookupsAndSingletons() throws Exception {
      TabularCatalog catalog = GraphQLCatalog.listDatasets(schemaRoot("bookstore-schema.json"));
      List<String> ids = catalog.datasets().stream().map(TabularDatasetRef::id).toList();

      assertTrue(ids.contains("orders"), "orders (connection-shaped) must be a dataset");
      assertTrue(ids.contains("customers"), "customers (connection-shaped) must be a dataset");
      assertTrue(ids.contains("products"), "products (plain list) must be a dataset -- G3");
      assertFalse(ids.contains("customer"),
         "customer(id: ID!) is a single-object lookup, never a dataset -- Q1");
      assertFalse(ids.contains("shop"), "shop is a singleton, never a dataset -- Q1");
   }

   @Test
   void listDatasetsOrderIsStableAcrossRepeatedCalls() throws Exception {
      JsonNode schema = schemaRoot("bookstore-schema.json");
      List<String> first = GraphQLCatalog.listDatasets(schema).datasets().stream()
         .map(TabularDatasetRef::id).toList();
      List<String> second = GraphQLCatalog.listDatasets(schema).datasets().stream()
         .map(TabularDatasetRef::id).toList();

      assertEquals(first, second, "TabularCatalog.datasets() order must be stable across calls");
   }

   // ===================================================================================
   // Dataset description -- what Rule A discards -- G4
   // ===================================================================================

   @Test
   void describeDatasetDescriptionNamesTheDroppedDanglingEdgeAndItsTargetType() throws Exception {
      TabularDatasetSchema orders =
         GraphQLCatalog.describeDataset(schemaRoot("bookstore-schema.json"), "orders");

      assertNotNull(orders.description());
      assertTrue(orders.description().contains("lineItems"),
         "must name the discarded field: " + orders.description());
      assertTrue(orders.description().contains("LineItem"),
         "must name the discarded field's target type: " + orders.description());
      assertTrue(orders.description().contains("no root Query field"),
         "must say WHY it was discarded: " + orders.description());
      // The source's own verbatim description stays a separate paragraph from the
      // connector-composed clauses -- never blended into one sentence (G19).
      assertTrue(orders.description().startsWith("A customer order."),
         "the source's own description must lead, verbatim: " + orders.description());
   }

   @Test
   void describeDatasetDescriptionMarksTheStructuralNotesBoundaryEvenWithAMultiParagraphSource()
      throws Exception
   {
      // bookstore-schema.json's own Order.description is single-line, which is why the suite
      // could not previously see this: a real, multi-paragraph source description already
      // contains its own blank-line paragraph break, so a bare "\n\n" is not a reliable boundary
      // marker between "the source said" and "the connector composed" (I3). This fixture's Order
      // description is genuinely two source-authored paragraphs, both verbatim.
      TabularDatasetSchema orders =
         GraphQLCatalog.describeDataset(schemaRoot("multi-paragraph-description-schema.json"),
            "orders");
      String description = orders.description();

      assertTrue(description.startsWith(
         "A customer order.\n\nOrders are created at checkout and update through fulfillment."),
         "both source-authored paragraphs must survive verbatim, in order: " + description);
      assertTrue(description.contains("-- GraphQLCatalog structural notes --"),
         "the boundary must be an explicit marker, not a positional \"\\n\\n\" that the source's " +
         "own second paragraph could be mistaken for: " + description);
      // The marker must come AFTER both of the source's own paragraphs, not between them --
      // otherwise the source's second paragraph would itself be misread as connector-composed.
      int markerIndex = description.indexOf("-- GraphQLCatalog structural notes --");
      int secondParagraphIndex = description.indexOf("Orders are created at checkout");
      assertTrue(secondParagraphIndex >= 0 && secondParagraphIndex < markerIndex,
         "the source's second paragraph must precede the structural-notes marker: " + description);
      assertTrue(description.contains("lineItems"), "composed clauses must still follow the " +
         "marker: " + description);
   }

   @Test
   void describeDatasetDescriptionDoesNotClaimAKeptReferenceWasDiscarded() throws Exception {
      TabularDatasetSchema orders =
         GraphQLCatalog.describeDataset(schemaRoot("bookstore-schema.json"), "orders");

      // "customer" becomes a real relationship (G10) -- an implementation that dumps every
      // non-scalar field into the "discarded" list indiscriminately would make the previous test
      // pass by accident while lying about "customer".
      assertFalse(orders.description().contains("customer -> dropped"),
         "'customer' is a kept relationship, not a dropped one: " + orders.description());
      assertTrue(orders.description().contains("customer -> relationship"),
         "a kept reference must still be recorded (as kept): " + orders.description());
   }

   // ===================================================================================
   // Columns and type mapping -- G5, G6, G7, G8, G9(keyColumns)
   // ===================================================================================

   @Test
   void valueObjectIsFlattenedToDottedColumnsNeverAsOneJsonColumn() throws Exception {
      TabularDatasetSchema orders =
         GraphQLCatalog.describeDataset(schemaRoot("bookstore-schema.json"), "orders");
      List<String> names = orders.columns().stream().map(TabularColumn::name).toList();

      assertTrue(names.contains("shipTo.city"));
      assertTrue(names.contains("shipTo.zip"));
      assertFalse(names.contains("shipTo"), "must never emit the value object itself as a column");
   }

   @Test
   void idColumnTypeIsAValidXSchemaConstantConsistentAcrossDatasets() throws Exception {
      JsonNode schema = schemaRoot("bookstore-schema.json");
      TabularDatasetSchema orders = GraphQLCatalog.describeDataset(schema, "orders");
      TabularDatasetSchema customers = GraphQLCatalog.describeDataset(schema, "customers");

      String ordersIdType = columnType(orders, "id");
      String customersIdType = columnType(customers, "id");

      assertEquals(XSchema.STRING, ordersIdType, "ID serializes as a string on the wire");
      assertEquals(ordersIdType, customersIdType, "the ID mapping must be consistent everywhere");
   }

   @Test
   void unrecognizedCustomScalarLandsOnNamedDefaultAndIsReportedLoudly() throws Exception {
      Logger logger = (Logger) LoggerFactory.getLogger(GraphQLCatalog.class);
      ListAppender<ILoggingEvent> appender = new ListAppender<>();
      appender.start();
      logger.addAppender(appender);
      TabularDatasetSchema orders;

      try {
         orders = GraphQLCatalog.describeDataset(schemaRoot("bookstore-schema.json"), "orders");
      }
      finally {
         logger.detachAppender(appender);
      }

      assertEquals(GraphQLCatalog.UNKNOWN_SCALAR_DEFAULT, columnType(orders, "total"),
         "an unrecognized custom scalar must still be present, on the named default -- never " +
         "silently absent");

      boolean warned = appender.list.stream().anyMatch(event ->
         event.getLevel() == Level.WARN && event.getFormattedMessage().contains("Money"));
      assertTrue(warned, "must WARN naming the unmapped scalar type ('Money'), got: " +
         appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
   }

   @Test
   void builtinScalarSetIsPinnedAtExactlyFive() {
      assertEquals(5, GraphQLCatalog.BUILTIN_SCALARS.size());
      assertEquals(Set.of("ID", "String", "Int", "Float", "Boolean"), GraphQLCatalog.BUILTIN_SCALARS);
   }

   @Test
   void columnsMayBeIncompleteIsAlwaysFalse() throws Exception {
      TabularDatasetSchema orders =
         GraphQLCatalog.describeDataset(schemaRoot("bookstore-schema.json"), "orders");
      assertTrue(orders.sampleable(), "bug #82632");
      // The flag only yields rows if core may sample this query class too.
      assertTrue(inetsoft.uql.tabular.SandboxSampleableQuery.class.isAssignableFrom(GraphQLQuery.class));
      assertFalse(orders.columnsMayBeIncomplete(),
         "introspection is declarative schema, never a bounded scan");
   }

   @Test
   void keyColumnsIsAlwaysEmpty_neverGuessedFromAnIdKindField() throws Exception {
      TabularDatasetSchema orders =
         GraphQLCatalog.describeDataset(schemaRoot("bookstore-schema.json"), "orders");
      assertEquals(List.of(), orders.keyColumns(),
         "vanilla introspection declares no primary key -- guessing 'id' by name would be the " +
         "exact inference the SPI forbids");
   }

   // ===================================================================================
   // Binding parameters -- G9
   // ===================================================================================

   @Test
   void paramsKeysAreRealGraphQLQueryBeanPropertiesNeverTheCharterParaphrase() throws Exception {
      Set<String> realProperties = TabularUtil.getPropertyMap(GraphQLQuery.class).keySet();
      // The charter's very first draft named this "paginationJsonPath" -- not a real property.
      assertTrue(realProperties.contains("paginationCountPath"));
      assertFalse(realProperties.contains("paginationJsonPath"));

      TabularDatasetSchema orders =
         GraphQLCatalog.describeDataset(schemaRoot("bookstore-schema.json"), "orders");

      for(String key : orders.params().keySet()) {
         assertTrue(realProperties.contains(key), "params key '" + key + "' is not a real " +
            "GraphQLQuery bean property (derived from TabularUtil.getPropertyMap) -- a real " +
            "binding could never fill it");
      }

      assertTrue(orders.params().containsKey("paginationCountPath"));
      assertFalse(orders.params().containsKey("paginationJsonPath"));
   }

   @Test
   void queryStringAndVariablesAreEmptyPaginationParamsAreFilled_connectionShapedDataset()
      throws Exception
   {
      TabularDatasetSchema orders =
         GraphQLCatalog.describeDataset(schemaRoot("bookstore-schema.json"), "orders");
      Map<String, String> params = orders.params();

      assertEquals("", params.get("queryString"), "user intent -- must not be catalog-invented");
      assertEquals("", params.get("variables"), "user intent -- Q2");
      assertEquals("true", params.get("usePagination"));
      assertEquals("true", params.get("cursorPagination"));
      assertEquals("after", params.get("paginationVariable"),
         "must be the REAL arg name read off introspection, not a guessed convention name");
      assertFalse(params.get("paginationCountPath").isBlank());
      assertTrue(params.get("jsonPath").contains("orders"));
   }

   @Test
   void plainListDatasetGetsAnExplicitPaginationChoiceNotSilence() throws Exception {
      TabularDatasetSchema products =
         GraphQLCatalog.describeDataset(schemaRoot("bookstore-schema.json"), "products");
      Map<String, String> params = products.params();

      // products has no args at all -- an explicit "false", never an absent/null key.
      assertEquals("false", params.get("usePagination"));
      assertEquals("", params.get("paginationVariable"));
      assertEquals("", params.get("paginationCountPath"));
      assertTrue(params.containsKey("usePagination"), "the choice must be explicit, not omitted");
   }

   // A one-root-field schema: items(first, after) -> ItemConnection { edges { node } [pageInfo]
   // [edge cursor] }, so each test varies exactly what the connection exposes to continue a walk.
   private JsonNode itemsSchema(boolean connectionHasPageInfo, boolean edgeHasCursor)
      throws Exception
   {
      String scalar = "{\"kind\":\"SCALAR\",\"name\":\"String\",\"ofType\":null}";
      String idType = "{\"kind\":\"SCALAR\",\"name\":\"ID\",\"ofType\":null}";
      String itemConn = "{\"kind\":\"OBJECT\",\"name\":\"ItemConnection\",\"ofType\":null}";
      String edgeList = "{\"kind\":\"LIST\",\"name\":null,\"ofType\":" +
         "{\"kind\":\"OBJECT\",\"name\":\"ItemEdge\",\"ofType\":null}}";
      String item = "{\"kind\":\"OBJECT\",\"name\":\"Item\",\"ofType\":null}";
      String pageInfo = "{\"kind\":\"OBJECT\",\"name\":\"PageInfo\",\"ofType\":null}";
      String intType = "{\"kind\":\"SCALAR\",\"name\":\"Int\",\"ofType\":null}";

      String json = "{\"queryType\":{\"name\":\"Query\"},\"types\":[" +
         "{\"kind\":\"OBJECT\",\"name\":\"Query\",\"fields\":[{\"name\":\"items\",\"args\":[" +
         "{\"name\":\"first\",\"type\":" + intType + "},{\"name\":\"after\",\"type\":" + scalar +
         "}],\"type\":" + itemConn + "}]}," +
         "{\"kind\":\"OBJECT\",\"name\":\"ItemConnection\",\"fields\":[" +
         "{\"name\":\"edges\",\"args\":[],\"type\":" + edgeList + "}" +
         (connectionHasPageInfo ? ",{\"name\":\"pageInfo\",\"args\":[],\"type\":" + pageInfo + "}" : "") +
         "]}," +
         "{\"kind\":\"OBJECT\",\"name\":\"ItemEdge\",\"fields\":[" +
         "{\"name\":\"node\",\"args\":[],\"type\":" + item + "}" +
         (edgeHasCursor ? ",{\"name\":\"cursor\",\"args\":[],\"type\":" + scalar + "}" : "") +
         "]}," +
         "{\"kind\":\"OBJECT\",\"name\":\"PageInfo\",\"fields\":[" +
         "{\"name\":\"endCursor\",\"args\":[],\"type\":" + scalar + "}]}," +
         "{\"kind\":\"OBJECT\",\"name\":\"Item\",\"fields\":[" +
         "{\"name\":\"id\",\"args\":[],\"type\":" + idType + "}]}" +
         "]}";
      return new ObjectMapper().readTree(json);
   }

   @Test
   void cursorPaginationUsesPageInfoEndCursorWhenTheConnectionDeclaresIt() throws Exception {
      Map<String, String> params =
         GraphQLCatalog.describeDataset(itemsSchema(true, true), "items").params();

      assertEquals("true", params.get("cursorPagination"));
      assertEquals("after", params.get("paginationVariable"));
      assertEquals("$.data.items.pageInfo.endCursor", params.get("paginationCountPath"));
   }

   @Test
   void cursorPaginationUsesTheLastEdgeCursorWhenTheConnectionHasNoPageInfo() throws Exception {
      Map<String, String> params =
         GraphQLCatalog.describeDataset(itemsSchema(false, true), "items").params();

      assertEquals("true", params.get("usePagination"));
      assertEquals("true", params.get("cursorPagination"));
      assertEquals("after", params.get("paginationVariable"));
      // A definite path: the cursor iterator accepts a String or an array, never a slice's List.
      assertEquals("$.data.items.edges[-1].cursor", params.get("paginationCountPath"));
   }

   @Test
   void noCursorPaginationWhenTheConnectionExposesNoCursorAtAll() throws Exception {
      Map<String, String> params =
         GraphQLCatalog.describeDataset(itemsSchema(false, false), "items").params();

      assertEquals("false", params.get("usePagination"));
      assertEquals("false", params.get("cursorPagination"));
      assertEquals("", params.get("paginationVariable"));
      assertEquals("", params.get("paginationCountPath"));
   }

   @Test
   void paginationHeuristicFallsThroughSafelyWhenArgsMatchNeitherPattern() throws Exception {
      // "logs" is connection-shaped but its only arg is "batchToken" -- matches neither the
      // cursor (after/cursor) nor the offset (offset/skip/page) pattern. Charter G21.
      TabularDatasetSchema logs =
         GraphQLCatalog.describeDataset(schemaRoot("bookstore-schema.json"), "logs");
      Map<String, String> params = logs.params();

      assertEquals("false", params.get("usePagination"));
      assertEquals("false", params.get("cursorPagination"));
      assertEquals("", params.get("paginationVariable"));
      assertEquals("", params.get("paginationCountPath"));
      assertFalse(logs.columns().isEmpty(), "must not throw or come back empty");
   }

   // ===================================================================================
   // Relationships -- G10, G11
   // ===================================================================================

   @Test
   void toOneReferenceToADatasetYieldsARelationship() throws Exception {
      TabularCatalog catalog = GraphQLCatalog.listDatasets(schemaRoot("bookstore-schema.json"));
      TabularRelationship rel = relationshipNamed(catalog, "orders.customer");

      assertNotNull(rel, "orders.customer -> customers relationship must exist");
      assertEquals("orders", rel.fromDataset());
      assertEquals("customers", rel.toDataset());
      assertEquals(List.of("customer.id"), rel.fromColumns());
      assertEquals(List.of("id"), rel.toColumns());
   }

   @Test
   void toOneReferenceAlsoAddsTheFlattenedIdColumnOnTheReferencingDataset() throws Exception {
      TabularDatasetSchema orders =
         GraphQLCatalog.describeDataset(schemaRoot("bookstore-schema.json"), "orders");
      assertEquals(XSchema.STRING, columnType(orders, "customer.id"));
   }

   @Test
   void danglingToManyReferenceNeverAppearsAsARelationshipEndpoint() throws Exception {
      TabularCatalog catalog = GraphQLCatalog.listDatasets(schemaRoot("bookstore-schema.json"));

      for(TabularRelationship rel : catalog.relationships()) {
         assertNotEquals("LineItem", rel.toDataset());
         assertNotEquals("LineItem", rel.fromDataset());
      }

      Set<String> datasetIds = catalog.datasets().stream().map(TabularDatasetRef::id)
         .collect(java.util.stream.Collectors.toSet());

      for(TabularRelationship rel : catalog.relationships()) {
         assertTrue(datasetIds.contains(rel.fromDataset()), "no dangling fromDataset endpoint");
         assertTrue(datasetIds.contains(rel.toDataset()), "no dangling toDataset endpoint");
      }
   }

   @Test
   void toManyReferenceWithATargetBackReferenceIsExpressedFromTheChildSide() throws Exception {
      // Order.reviews: [Review!]! (to-many, plain list) -- Review IS a root-level dataset
      // ("reviews") and carries its own to-one back-reference field "order" pointing at Order.
      // The edge must be built from the CHILD's ("reviews") own side -- reconcile Δ2 case (a).
      TabularCatalog catalog = GraphQLCatalog.listDatasets(schemaRoot("bookstore-schema.json"));
      TabularRelationship rel = relationshipNamed(catalog, "reviews.order");

      assertNotNull(rel, "expected a single 'reviews.order' relationship, got: " +
         catalog.relationships());
      assertEquals("reviews", rel.fromDataset());
      assertEquals("orders", rel.toDataset());
      assertEquals(List.of("order.id"), rel.fromColumns());
      assertEquals(List.of("id"), rel.toColumns());

      // Computed independently from BOTH directions (Order's own to-many field, and Review's own
      // to-one back-reference field) -- must collapse to exactly ONE relationship, not two
      // duplicate entries under the same name (which TabularCatalogService would reject).
      long matching = catalog.relationships().stream()
         .filter(r -> "reviews.order".equals(r.name())).count();
      assertEquals(1, matching, "the two independent computations of the same edge must " +
         "de-duplicate to exactly one relationship");
   }

   @Test
   void toManyReferenceWithNoBackReferenceIsDroppedNotGuessed() throws Exception {
      // Order.tags: [Tag!]! -- Tag IS a root-level dataset ("tags"), but has no field pointing
      // back to Order. Must be dropped and recorded, never emitted with an invented fromColumns.
      // Reconcile Δ2 case (b).
      TabularCatalog catalog = GraphQLCatalog.listDatasets(schemaRoot("bookstore-schema.json"));
      assertNull(relationshipNamed(catalog, "tags.order"));

      for(TabularRelationship rel : catalog.relationships()) {
         assertFalse("orders".equals(rel.fromDataset()) && "tags".equals(rel.toDataset()));
         assertFalse("tags".equals(rel.fromDataset()) && "orders".equals(rel.toDataset()));
      }

      TabularDatasetSchema orders =
         GraphQLCatalog.describeDataset(schemaRoot("bookstore-schema.json"), "orders");
      assertTrue(orders.description().contains("tags -> dropped"),
         "must record the drop: " + orders.description());
      assertTrue(orders.description().contains("no to-one back-reference"),
         "must say WHY: " + orders.description());
      assertTrue(orders.columns().stream().noneMatch(c -> c.name().startsWith("tags")),
         "no invented column for a to-many field with no join column");
   }

   @Test
   void relationshipNamesAreInjectiveOverDatasetAndColumn_dotSeparatorNeverCollides()
      throws Exception
   {
      TabularCatalog catalog = GraphQLCatalog.listDatasets(schemaRoot("naming-collision-schema.json"));

      // Joined with '_' these would BOTH become "orders_customer_id" -- a real collision. Joined
      // with '.' (GraphQL names never contain '.') they stay distinct.
      assertNotNull(relationshipNamed(catalog, "orders_customer.id"));
      assertNotNull(relationshipNamed(catalog, "orders.customer_id"));
      assertNotEquals(relationshipNamed(catalog, "orders_customer.id"),
         relationshipNamed(catalog, "orders.customer_id"));

      Set<String> names = catalog.relationships().stream().map(TabularRelationship::name)
         .collect(java.util.stream.Collectors.toSet());
      assertEquals(catalog.relationships().size(), names.size(), "no name collisions at all");
   }

   // ===================================================================================
   // Depth limits -- G22
   // ===================================================================================

   @Test
   void ofTypeChainDeeperThanSixLevelsLandsOnUnknownScalarDefaultRatherThanCrashing()
      throws Exception
   {
      TabularDatasetSchema deep =
         GraphQLCatalog.describeDataset(schemaRoot("depth-limit-schema.json"), "deepRecords");
      assertEquals(GraphQLCatalog.UNKNOWN_SCALAR_DEFAULT, columnType(deep, "value"),
         "a type nested deeper than MAX_UNWRAP_DEPTH must default, never throw");
   }

   @Test
   void ofTypeChainWrappedExactlySixLevelsStillResolves() throws Exception {
      // The boundary MAX_UNWRAP_DEPTH's own comment claims to support: exactly 6 NON_NULL/LIST
      // wrapper layers, matching how deep the introspection query's own ofType nesting reaches.
      // Regression test for the off-by-one where the loop only inspected 6 of the 7 positions the
      // query fetches (I1) -- "value" (7 layers, genuinely unresolvable) passed either way, so it
      // could not have caught this.
      TabularDatasetSchema deep =
         GraphQLCatalog.describeDataset(schemaRoot("depth-limit-schema.json"), "deepRecords");
      assertEquals(XSchema.STRING, columnType(deep, "exactlySix"),
         "a type wrapped exactly MAX_UNWRAP_DEPTH deep is exactly what the query resolves, and " +
         "must not default to unknown");
   }

   @Test
   void doublyNestedValueObjectIsDroppedNotRecursedIntoOrCrashed() throws Exception {
      TabularDatasetSchema deep =
         GraphQLCatalog.describeDataset(schemaRoot("depth-limit-schema.json"), "deepRecords");
      List<String> names = deep.columns().stream().map(TabularColumn::name).toList();

      assertTrue(names.contains("wrapper.flat"), "one level of flattening must still work");
      assertFalse(names.contains("wrapper.inner"), "a doubly-nested object is not flattened");
      assertFalse(names.contains("wrapper.inner.deep"), "never recursed into");
   }

   // ===================================================================================
   // List-valued scalar/enum fields -- review round from PR #5090
   // ===================================================================================

   @Test
   void scalarListFieldProducesNoColumnAndIsRecordedInTheDatasetDescription() throws Exception {
      TabularDatasetSchema items =
         GraphQLCatalog.describeDataset(schemaRoot("list-field-schema.json"), "items");

      assertTrue(items.columns().stream().noneMatch(c -> c.name().equals("tags")),
         "a scalar list ([String!]!) has no honest single-value column form: " + items.columns());
      assertTrue(items.description().contains("tags -> dropped: list of scalar 'String'"),
         "must name the field and why it was dropped: " + items.description());
   }

   @Test
   void enumListFieldProducesNoColumnAndIsRecordedInTheDatasetDescription() throws Exception {
      TabularDatasetSchema items =
         GraphQLCatalog.describeDataset(schemaRoot("list-field-schema.json"), "items");

      assertTrue(items.columns().stream().noneMatch(c -> c.name().equals("categories")),
         "an enum list ([Category!]!) has no honest single-value column form: " +
         items.columns());
      assertTrue(items.description().contains("categories -> dropped: list of enum 'Category'"),
         "must name the field and why it was dropped: " + items.description());
   }

   @Test
   void valueObjectScalarListProducesNoColumnAndNoDatasetClause_droppedAtDebugOnly()
      throws Exception
   {
      Logger logger = (Logger) LoggerFactory.getLogger(GraphQLCatalog.class);
      Level originalLevel = logger.getLevel();
      ListAppender<ILoggingEvent> appender = new ListAppender<>();
      appender.start();
      logger.setLevel(Level.DEBUG);
      logger.addAppender(appender);
      TabularDatasetSchema items;

      try {
         items = GraphQLCatalog.describeDataset(schemaRoot("list-field-schema.json"), "items");
      }
      finally {
         logger.detachAppender(appender);
         logger.setLevel(originalLevel);
      }

      assertTrue(items.columns().stream().noneMatch(c -> c.name().equals("price.currencyCodes")),
         "a scalar list one level down inside a value object has no single-value column form " +
         "either: " + items.columns());
      assertFalse(items.description().contains("currencyCodes"),
         "a value object's contents are an implementation detail of its parent field, not a " +
         "dataset-level fact -- must not add a description clause: " + items.description());

      boolean debugged = appender.list.stream().anyMatch(event ->
         event.getLevel() == Level.DEBUG && event.getFormattedMessage().contains("currencyCodes"));
      assertTrue(debugged, "must still be reported, at DEBUG rather than as a dataset clause: " +
         appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
   }

   @Test
   void nonListScalarAndEnumOnTheSameTypeStillProduceTheirColumns() throws Exception {
      // The contrast case: proves the fix discriminates on isList() rather than dropping every
      // scalar/enum field of a type that also happens to have a list field.
      TabularDatasetSchema items =
         GraphQLCatalog.describeDataset(schemaRoot("list-field-schema.json"), "items");

      assertEquals(XSchema.STRING, columnType(items, "name"));
      assertEquals(XSchema.STRING, columnType(items, "status"),
         "an enum value always serializes as a string");
      assertEquals(XSchema.DOUBLE, columnType(items, "price.amount"),
         "the value object's own non-list scalar must still flatten to a column");

      List<String> names = items.columns().stream().map(TabularColumn::name).toList();
      assertTrue(names.containsAll(List.of("id", "name", "status", "price.amount")),
         "surviving columns: " + names);
      assertFalse(names.stream().anyMatch(n -> n.startsWith("tags") || n.startsWith("categories")
         || n.equals("price.currencyCodes")), "no invented columns for dropped list fields: " +
         names);
   }

   // ===================================================================================
   // describeDataset error handling
   // ===================================================================================

   @Test
   void describeDatasetForANonDatasetIdThrows() throws Exception {
      JsonNode schema = schemaRoot("bookstore-schema.json");
      Exception ex = assertThrows(IllegalArgumentException.class,
         () -> GraphQLCatalog.describeDataset(schema, "customer"));
      assertTrue(ex.getMessage().contains("customer"));
   }

   @Test
   void describeDatasetForAnUnknownIdThrows() throws Exception {
      JsonNode schema = schemaRoot("bookstore-schema.json");
      Exception ex = assertThrows(IllegalArgumentException.class,
         () -> GraphQLCatalog.describeDataset(schema, "no-such-dataset"));
      assertTrue(ex.getMessage().contains("no-such-dataset"));
   }

   // ===================================================================================
   // helpers
   // ===================================================================================

   private static String columnType(TabularDatasetSchema schema, String columnName) {
      return schema.columns().stream().filter(c -> columnName.equals(c.name()))
         .map(TabularColumn::type).findFirst()
         .orElseThrow(() -> new AssertionError("no column named '" + columnName + "' in " +
            schema.columns()));
   }

   private static TabularRelationship relationshipNamed(TabularCatalog catalog, String name) {
      return catalog.relationships().stream().filter(r -> name.equals(r.name())).findFirst()
         .orElse(null);
   }

   // ===================================================================================
   // Fields that require an argument -- described only when a query can select them as written
   // ===================================================================================

   private static final String STR = "{\"kind\":\"SCALAR\",\"name\":\"String\",\"ofType\":null}";
   private static final String ID_T = "{\"kind\":\"SCALAR\",\"name\":\"ID\",\"ofType\":null}";

   private static String nonNull(String inner) {
      return "{\"kind\":\"NON_NULL\",\"name\":null,\"ofType\":" + inner + "}";
   }

   private static String obj(String name) {
      return "{\"kind\":\"OBJECT\",\"name\":\"" + name + "\",\"ofType\":null}";
   }

   /** One argument; {@code type} may be null to omit the key, {@code dflt} null to omit it. */
   private static String arg(String name, String type, String dflt) {
      return "{\"name\":\"" + name + "\"" + (type == null ? "" : ",\"type\":" + type) +
         (dflt == null ? "" : ",\"defaultValue\":" + dflt) + "}";
   }

   private static String field(String name, String type, String... args) {
      return "{\"name\":\"" + name + "\",\"args\":[" + String.join(",", args) +
         "],\"type\":" + type + "}";
   }

   /** items -> ItemConnection -> Item(itemFields), plus Meta{key,value} and Count{count}. */
   private JsonNode argSchema(String itemFields, String extraTypes) throws Exception {
      String edgeList = "{\"kind\":\"LIST\",\"name\":null,\"ofType\":" + obj("ItemEdge") + "}";
      String json = "{\"queryType\":{\"name\":\"Query\"},\"types\":[" +
         "{\"kind\":\"OBJECT\",\"name\":\"Query\",\"fields\":[" +
         field("items", obj("ItemConnection"), arg("first", STR, null), arg("after", STR, null)) +
         "]}," +
         "{\"kind\":\"OBJECT\",\"name\":\"ItemConnection\",\"fields\":[" +
         field("edges", edgeList) + "," + field("pageInfo", obj("PageInfo")) + "]}," +
         "{\"kind\":\"OBJECT\",\"name\":\"ItemEdge\",\"fields\":[" +
         field("node", obj("Item")) + "]}," +
         "{\"kind\":\"OBJECT\",\"name\":\"PageInfo\",\"fields\":[" +
         field("endCursor", STR) + "]}," +
         "{\"kind\":\"OBJECT\",\"name\":\"Meta\",\"fields\":[" +
         field("key", STR) + "," + field("value", STR) + "]}," +
         "{\"kind\":\"OBJECT\",\"name\":\"Count\",\"fields\":[" + field("count", STR) + "]}," +
         "{\"kind\":\"OBJECT\",\"name\":\"Item\",\"fields\":[" + itemFields + "]}" +
         extraTypes + "]}";
      return new ObjectMapper().readTree(json);
   }

   private List<String> itemColumns(JsonNode schema) {
      return GraphQLCatalog.describeDataset(schema, "items").columns().stream()
         .map(TabularColumn::name).toList();
   }

   @Test
   void fieldWithRequiredArgumentIsNotDescribedAsAColumn() throws Exception {
      String fields = field("id", ID_T) + "," +
         field("inCollection", nonNull(STR), arg("id", nonNull(ID_T), null)) + "," +
         field("note", STR, arg("lang", STR, null));
      TabularDatasetSchema items =
         GraphQLCatalog.describeDataset(argSchema(fields, ""), "items");
      List<String> names = items.columns().stream().map(TabularColumn::name).toList();

      assertEquals(List.of("id", "note"), names,
         "a required-argument scalar is dropped, an optional-argument one stays");
      assertTrue(items.description().contains("inCollection -> dropped: requires argument 'id'"),
         "the drop is recorded like the other dropped fields: " + items.description());
   }

   @Test
   void valueObjectFieldWithRequiredArgumentIsNotFlattened() throws Exception {
      String fields = field("id", ID_T) + "," +
         field("metafield", obj("Meta"), arg("key", nonNull(STR), null)) + "," +
         field("countIn", obj("Count"), arg("collectionId", nonNull(ID_T), null));

      assertEquals(List.of("id"), itemColumns(argSchema(fields, "")));
   }

   @Test
   void valueObjectSubFieldWithRequiredArgumentIsSkippedSiblingsKept() throws Exception {
      String fields = field("id", ID_T) + "," + field("meta", obj("Meta2"));
      String extra = ",{\"kind\":\"OBJECT\",\"name\":\"Meta2\",\"fields\":[" +
         field("plain", STR) + "," + field("needsKey", STR, arg("key", nonNull(STR), null)) + "]}";

      assertEquals(List.of("id", "meta.plain"), itemColumns(argSchema(fields, extra)));
   }

   @Test
   void listWrappedNonNullArgumentIsRequiredButNullableListIsNot() throws Exception {
      String listNonNull = nonNull("{\"kind\":\"LIST\",\"name\":null,\"ofType\":" +
         nonNull(ID_T) + "}");
      String nullableList = "{\"kind\":\"LIST\",\"name\":null,\"ofType\":" + nonNull(ID_T) + "}";
      String fields = field("id", ID_T) + "," +
         field("a", STR, arg("ids", listNonNull, null)) + "," +
         field("b", STR, arg("ids", nullableList, null));

      assertEquals(List.of("id", "b"), itemColumns(argSchema(fields, "")));
   }

   @Test
   void nonNullArgumentWithDefaultValueIsNotRequired() throws Exception {
      String fields = field("id", ID_T) + "," +
         field("withDefault", STR, arg("first", nonNull(STR), "\"10\""));

      assertEquals(List.of("id", "withDefault"), itemColumns(argSchema(fields, "")));
   }

   @Test
   void argumentWithoutTypeOrDefaultKeysIsTreatedAsNotRequired() throws Exception {
      // A server that omits type/defaultValue from the introspection answer must not empty the
      // catalog: every such field keeps today's behavior.
      String fields = field("id", ID_T) + "," + field("bare", STR, arg("x", null, null));

      assertEquals(List.of("id", "bare"), itemColumns(argSchema(fields, "")));
   }

   @Test
   void requiredArgumentHelperNamesTheFirstRequiredArgument() throws Exception {
      // findIdField / findToOneBackReference use the same helper to skip such fields
      JsonNode f = new ObjectMapper().readTree(field("id", ID_T, arg("a", STR, null),
         arg("k", nonNull(STR), null), arg("z", nonNull(STR), null)));

      assertEquals("k", GraphQLCatalog.requiredArgument(f));
      assertNull(GraphQLCatalog.requiredArgument(
         new ObjectMapper().readTree(field("id", ID_T, arg("a", STR, null)))));
   }

   @Test
   void introspectionQueryFetchesArgumentTypeKindAndDefaultButNoDeeperNesting() {
      String q = GraphQLIntrospectionClient.INTROSPECTION_QUERY;

      assertTrue(q.contains("args { name defaultValue type { kind } }"), q);
      // the new args selection nests 2 levels under a field; the existing ofType chain is deeper
      long maxDepth = 0;
      long depth = 0;

      for(char c : q.toCharArray()) {
         if(c == '{') {
            depth++;
            maxDepth = Math.max(maxDepth, depth);
         }
         else if(c == '}') {
            depth--;
         }
      }

      // query(1) > __schema(2) > types(3) > fields(4) > args(5) > type(6) is the args branch; the
      // type/ofType chain below fields reaches 11 -- the args branch must stay inside it
      assertEquals(11, maxDepth, "the introspection query must not nest deeper than before");
   }
}
