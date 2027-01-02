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
package inetsoft.web.composer;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XNode;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.UserVariable;
import inetsoft.web.composer.model.*;
import inetsoft.web.composer.ws.assembly.VariableAssemblyModelInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.text.Collator;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #86431: the search of the worksheet Insert tab. The listings and the meta data are mocked;
 * criterion ids are those of the run's criteria.md and expected values come from the issue.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WorksheetSearchServiceTest {
   private final Map<String, List<TreeNodeModel>> listings = new HashMap<>();
   private final Set<String> signIn = new HashSet<>();
   private final List<Boolean> physicalFlags = new ArrayList<>();
   // the table names of each database, and those that are held
   private final Map<String, List<String>> tables = new HashMap<>();
   private final Set<String> held = new HashSet<>();
   private final Set<String> broken = new HashSet<>();
   private final Map<String, CountDownLatch> slow = new HashMap<>();
   private final Map<String, AtomicInteger> loads = new ConcurrentHashMap<>();
   // the entries the service listed, and the data sources the user may not read
   private final List<AssetEntry> listed = new ArrayList<>();
   private final Set<String> denied = new HashSet<>();
   private XRepository xRepository;
   private AbstractAssetEngine engine;
   private WorksheetSearchService service;

   @BeforeEach
   void setUp() throws Exception {
      AssetTreeService treeService = mock(AssetTreeService.class);
      engine = mock(AbstractAssetEngine.class);
      xRepository = mock(XRepository.class);
      when(treeService.getNodes(anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
                                anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
                                anyBoolean(), anyBoolean(), anyBoolean(), any(), any()))
         .thenAnswer(call -> {
            physicalFlags.add(call.getArgument(10));
            LoadAssetTreeNodesEvent event = call.getArgument(11);
            AssetEntry target = event.targetEntry();
            String path = target == null ? "" : target.getScope() + ":" + target.getPath();

            if(target != null) {
               listed.add(target);

               // as QueryManagerService.checkAssetTreeEntryPermission: a root is not checked
               if(target.getScope() == AssetRepository.QUERY_SCOPE && target.isDataSource() &&
                  !target.isRoot() && denied.contains(target.getProperty("prefix")))
               {
                  throw new java.lang.SecurityException("no READ");
               }
            }

            var result = LoadAssetTreeNodesValidator.builder()
               .treeNodeModel(TreeNodeModel.builder()
                  .children(listings.getOrDefault(path, List.of())).build());

            if(signIn.contains(path)) {
               UserVariable variable = new UserVariable("password");
               result.parameters(List.of(new VariableAssemblyModelInfo(variable)));
            }

            return result.build();
         });
      when(engine.walkPhysicalEntries(any(), any(), anyBoolean(), any(), any()))
         .thenAnswer(call -> walk(call.getArgument(0), call.getArgument(2), call.getArgument(3),
                                  call.getArgument(4)));
      service = new WorksheetSearchService(treeService, engine, xRepository);
   }

   // a database with the folder TABLE holding its tables
   private boolean walk(AssetEntry source, boolean isHeld,
                        AbstractAssetEngine.PhysicalMetaData metaData,
                        BiConsumer<AssetEntry, List<AssetEntry>> visitor) throws Exception
   {
      String name = source.getPath();

      if(!isHeld) {
         loads.computeIfAbsent(name, k -> new AtomicInteger()).incrementAndGet();

         if(slow.containsKey(name)) {
            slow.get(name).await(5, TimeUnit.SECONDS);
         }

         if(broken.contains(name)) {
            return false;
         }
      }
      else if(!held.contains(name)) {
         return false;
      }

      AssetEntry folder = physical(AssetEntry.Type.PHYSICAL_FOLDER, source, name + "/TABLE");
      visitor.accept(folder, List.of());

      for(String table : tables.getOrDefault(name, List.of())) {
         visitor.accept(
            physical(AssetEntry.Type.PHYSICAL_TABLE, source, folder.getPath() + "/" + table),
            List.of(folder));
      }

      return true;
   }

   private static AssetEntry physical(AssetEntry.Type type, AssetEntry source, String path) {
      AssetEntry entry = new AssetEntry(AssetRepository.QUERY_SCOPE, type, path, null);
      entry.setProperty("prefix", source.getPath());
      return entry;
   }

   private static AssetEntry entry(AssetEntry.Type type, String path) {
      boolean worksheet = type == AssetEntry.Type.WORKSHEET || type == AssetEntry.Type.FOLDER;
      AssetEntry entry = new AssetEntry(
         worksheet ? AssetRepository.GLOBAL_SCOPE : AssetRepository.QUERY_SCOPE, type, path,
         null);
      entry.setProperty("prefix", path);
      return entry;
   }

   private static TreeNodeModel node(String label, AssetEntry entry, TreeNodeModel... children) {
      return TreeNodeModel.builder().label(label).data(entry).children(List.of(children)).build();
   }

   private static TreeNodeModel database(String path) {
      AssetEntry entry = entry(AssetEntry.Type.DATA_SOURCE, path);
      entry.setProperty(AssetEntry.DATA_SOURCE_TYPE, "jdbc");
      return node(path, entry);
   }

   private static TreeNodeModel worksheet(String path) {
      return node(path.substring(path.lastIndexOf('/') + 1),
                  entry(AssetEntry.Type.WORKSHEET, path));
   }

   // the top level: the data source root with the given sources, and the worksheets
   private void top(List<TreeNodeModel> sources, TreeNodeModel... worksheets) {
      AssetEntry sourceRoot = entry(AssetEntry.Type.DATA_SOURCE_FOLDER, "/");
      AssetEntry worksheetRoot = entry(AssetEntry.Type.FOLDER, "/");
      listings.put("", List.of(node("Data Source", sourceRoot),
                               node("Global Worksheet", worksheetRoot)));
      listings.put(key(sourceRoot), sources);
      listings.put(key(worksheetRoot), List.of(worksheets));
   }

   private static String key(AssetEntry entry) {
      return entry.getScope() + ":" + entry.getPath();
   }

   private WorksheetSearchResult search(String query, boolean loadTables, String... shown)
      throws Exception
   {
      return service.search(new WorksheetSearchRequest(
         null, null, query, null, loadTables, List.of(shown)), null);
   }

   private static List<String> labels(WorksheetSearchResult result) {
      return result.hits().stream().map(hit -> hit.node().label()).toList();
   }

   @Test
   void namesSortWithSpaceAndUnderscoreBeforeLetters() {
      Collator collator = Collator.getInstance(Locale.US);
      collator.setStrength(Collator.SECONDARY);
      List<String> names = new ArrayList<>(
         List.of("Orders", "ORDER_DETAILS", "Order Model", "Order", "Order Details"));
      names.sort((a, b) -> WorksheetSearchService.compareNames(collator, a, b));

      // 4m, mockup 03
      assertEquals(List.of("Order", "Order Details", "Order Model", "ORDER_DETAILS", "Orders"),
                   names);
   }

   @Test
   void hitsBelowTheTopStartWithTheQueryFirstAndCarryTheirAncestors() throws Exception {
      AssetEntry examples = entry(AssetEntry.Type.FOLDER, "Examples");
      top(List.of(), node("Examples", examples), worksheet("census top"));
      listings.put(key(examples), List.of(worksheet("Examples/US Census"),
                                          worksheet("Examples/Census Data"),
                                          worksheet("Examples/Sales")));

      WorksheetSearchResult result = search("  CENSUS ", false);

      // 4a/4c/4m: starts-with before contains; what is in the Worksheets row is below the top
      assertEquals(List.of("Census Data", "census top", "US Census"), labels(result));
      // 1b: "Worksheets › Examples"
      assertEquals(List.of("Worksheets", "Examples"), result.hits().get(0).ancestors()
         .stream().map(WorksheetSearchResult.Ancestor::label).toList());
      // 20a: nothing is listed with physical tables, which would connect
      assertFalse(physicalFlags.contains(true));
   }

   @Test
   void theOpenWorksheetAndTabularSourcesAreNeverHits() throws Exception {
      AssetEntry folder = entry(AssetEntry.Type.DATA_SOURCE_FOLDER, "Data");
      AssetEntry rest = entry(AssetEntry.Type.DATA_SOURCE, "Data/Rest sales");
      rest.setProperty(AssetEntry.DATA_SOURCE_TYPE, "Rest.JSON");
      TreeNodeModel self = worksheet("sales mine");
      AssetEntry inner = entry(AssetEntry.Type.FOLDER, "Mine");
      top(List.of(node("Data", folder)), node("Mine", inner));
      listings.put(key(folder), List.of(node("Rest sales", rest)));
      listings.put(key(inner), List.of(self));

      WorksheetSearchResult result = service.search(new WorksheetSearchRequest(
         null, null, "sales", ((AssetEntry) self.data()).toIdentifier(), false, List.of()), null);

      // 4k
      assertEquals(List.of(), labels(result));
   }

   @Test
   void showsAtMostOneHundredAndSaysItCut() throws Exception {
      AssetEntry folder = entry(AssetEntry.Type.FOLDER, "F");
      top(List.of(), node("F", folder));
      listings.put(key(folder), IntStream.range(0, 101)
         .mapToObj(i -> worksheet(String.format("F/row %03d", i))).toList());

      WorksheetSearchResult result = search("row", false);

      // 12a/D14: ordered, then cut
      assertEquals(100, result.hits().size());
      assertEquals("row 099", result.hits().get(99).node().label());
      assertTrue(result.more());
   }

   @Test
   void aSourceThatNeedsSignInIsNamedAndNothingOfItReturned() throws Exception {
      AssetEntry folder = entry(AssetEntry.Type.DATA_SOURCE_FOLDER, "Data");
      top(List.of(node("Data", folder)));
      listings.put(key(folder), List.of(database("Warehouse")));
      signIn.add(AssetRepository.QUERY_SCOPE + ":Warehouse");
      tables.put("Warehouse", List.of("SALES"));
      held.add("Warehouse");

      WorksheetSearchResult result = search("sales", false);

      // S5/18a
      assertEquals(List.of("Warehouse"), result.signIn());
      assertEquals(List.of(), labels(result));
      assertFalse(result.tablesMissing());
   }

   @Test
   void heldTablesAreFoundAndOthersOnlyByTheTableRequest() throws Exception {
      AssetEntry folder = entry(AssetEntry.Type.DATA_SOURCE_FOLDER, "Data");
      top(List.of(node("Data", folder)));
      listings.put(key(folder), List.of(database("Orders"), database("Sales")));
      tables.put("Orders", List.of("CUSTOMERS"));
      tables.put("Sales", List.of("CUSTOMS"));
      held.add("Orders");

      WorksheetSearchResult first = search("cus", false);

      // 20b/P9: no database is connected to; the TABLE folders are not hits (4j)
      assertEquals(List.of("CUSTOMERS"), labels(first));
      assertTrue(first.tablesMissing());
      assertTrue(loads.isEmpty());

      AssetEntry shown = (AssetEntry) first.hits().get(0).node().data();
      WorksheetSearchResult second =
         search("cus", true, shown.toIdentifier() + "\n" + shown.getProperty("prefix"));

      // D15: only the hits not shown, and only the database without names connects
      assertEquals(List.of("CUSTOMS"), labels(second));
      assertEquals(Set.of("Sales"), loads.keySet());
      assertFalse(second.timedOut());
   }

   @Test
   void aFailedAndASlowDatabaseDoNotStopTheOthers() throws Exception {
      AssetEntry folder = entry(AssetEntry.Type.DATA_SOURCE_FOLDER, "Data");
      top(List.of(node("Data", folder)));
      listings.put(key(folder),
                   List.of(database("Slow"), database("Down"), database("Good")));
      tables.put("Good", List.of("ITEMS"));
      broken.add("Down");
      slow.put("Slow", new CountDownLatch(1));
      service.timeLimit = 500;

      try {
         WorksheetSearchResult result = search("items", true);

         // 21a/21b/21c
         assertEquals(List.of("ITEMS"), labels(result));
         assertEquals(List.of("Down"), result.notConnected());
         assertTrue(result.timedOut());

         // 21d: the source that is still running is not asked again
         assertTrue(search("items", true).timedOut());
         assertEquals(1, loads.get("Slow").get());
      }
      finally {
         slow.get("Slow").countDown();
      }
   }

   // an entity is a row; its columns are never listed, and the table request skips models
   @Test
   void entitiesAreNeverListedAndModelsNotByTheTableRequest() throws Exception {
      AssetEntry folder = entry(AssetEntry.Type.DATA_SOURCE_FOLDER, "Data");
      TreeNodeModel source = database("Orders");
      AssetEntry model = entry(AssetEntry.Type.LOGIC_MODEL, "Orders/Model");
      AssetEntry entity = entry(AssetEntry.Type.TABLE, "Orders/Model/Customer");
      top(List.of(node("Data", folder)));
      listings.put(key(folder), List.of(source));
      listings.put(key((AssetEntry) source.data()), List.of(node("Model", model)));
      listings.put(key(model), List.of(node("Customer", entity)));

      assertEquals(List.of("Customer"), labels(search("cust", false)));
      assertTrue(listed.contains(model));
      assertFalse(listed.contains(entity));

      listed.clear();
      search("cust", true);
      assertFalse(listed.contains(model));
      assertFalse(listed.contains(entity));
   }

   @Test
   void aSearchWaitsForAnotherLoadingTheSameDatabase() throws Exception {
      AssetEntry folder = entry(AssetEntry.Type.DATA_SOURCE_FOLDER, "Data");
      top(List.of(node("Data", folder)));
      listings.put(key(folder), List.of(database("Slow")));
      tables.put("Slow", List.of("ITEMS"));
      CountDownLatch release = new CountDownLatch(1);
      slow.put("Slow", release);
      ExecutorService pool = Executors.newFixedThreadPool(2);

      try {
         Future<WorksheetSearchResult> first = pool.submit(() -> search("items", true));

         for(int i = 0; i < 200 && !loads.containsKey("Slow"); i++) {
            Thread.sleep(10);
         }

         Future<WorksheetSearchResult> second = pool.submit(() -> search("items", true));
         Thread.sleep(300);

         // not asked a second time while the first load runs
         assertEquals(1, loads.get("Slow").get());
         assertFalse(second.isDone());
         release.countDown();

         for(Future<WorksheetSearchResult> future : List.of(first, second)) {
            WorksheetSearchResult result = future.get(10, TimeUnit.SECONDS);
            assertEquals(List.of("ITEMS"), labels(result));
            assertFalse(result.timedOut());
         }
      }
      finally {
         release.countDown();
         pool.shutdown();
         assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS));
      }
   }

   private static AssetEntry crafted(int scope, AssetEntry.Type type, String path, String prefix) {
      AssetEntry entry = new AssetEntry(scope, type, path, null);

      if(prefix != null) {
         entry.setProperty("prefix", prefix);
      }

      return entry;
   }

   private WorksheetSearchResult searchAt(AssetEntry level, AssetEntry parent) throws Exception {
      return service.search(
         new WorksheetSearchRequest(level, parent, "", null, true, List.of()), null);
   }

   // review B1: no level the client builds may reach a database the user cannot read
   @Test
   void aCraftedLevelCannotReachADeniedDatabase() throws Exception {
      int query = AssetRepository.QUERY_SCOPE;
      int global = AssetRepository.GLOBAL_SCOPE;
      denied.add("Payroll");
      tables.put("Payroll", List.of("SALARY"));
      held.add("Payroll");

      for(AssetEntry.Type type : List.of(
         AssetEntry.Type.DATA_SOURCE, AssetEntry.Type.PHYSICAL_FOLDER))
      {
         for(AssetEntry level : List.of(
            crafted(query, type, "/", "Payroll"), crafted(global, type, "x", "Payroll"),
            crafted(query, type, "Orders", "Payroll"), crafted(query, type, "/", "/"),
            crafted(query, type, "Payroll", ""), crafted(query, type, "Payroll", null)))
         {
            assertThrows(java.lang.SecurityException.class, () -> searchAt(level, null),
                         level.toString() + level.getProperty("prefix"));
         }
      }

      AssetEntry folder =
         crafted(query, AssetEntry.Type.DATA_MODEL_FOLDER, "Payroll/f", "Payroll");

      for(String prefix : new String[] { "Payroll", "/", null }) {
         AssetEntry parent = crafted(query, AssetEntry.Type.DATA_SOURCE, "/", prefix);
         assertThrows(java.lang.SecurityException.class, () -> searchAt(folder, parent));
      }

      verify(engine, never()).walkPhysicalEntries(any(), any(), anyBoolean(), any(), any());
   }

   @Test
   void onlyAnEntryBuiltByTheServerIsListedAndWalked() throws Exception {
      AssetEntry level = crafted(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.DATA_SOURCE, "/", "Orders");
      level.setProperty("additional", "other");
      held.add("Orders");

      searchAt(level, null);

      AssetEntry source = listed.get(0);
      assertEquals(AssetRepository.QUERY_SCOPE, source.getScope());
      assertEquals("Orders", source.getPath());
      assertEquals("Orders", source.getProperty("prefix"));
      assertNull(source.getProperty("additional"));
      verify(engine).walkPhysicalEntries(
         same(source), any(), anyBoolean(), any(), any());

      // a data source folder lists by its path, whatever its prefix says
      listed.clear();
      searchAt(crafted(AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE_FOLDER,
                       "Public", "Private"), null);
      assertEquals("Public", listed.get(0).getProperty("prefix"));
   }

   @Test
   void aCraftedWorksheetFolderOrModelListsNothingElse() throws Exception {
      // in the query scope a folder would list the data sources of its prefix
      AssetEntry folder = crafted(
         AssetRepository.QUERY_SCOPE, AssetEntry.Type.FOLDER, "/", "Payroll");
      assertThrows(java.lang.SecurityException.class, () -> searchAt(folder, null));

      AssetEntry model = crafted(
         AssetRepository.QUERY_SCOPE, AssetEntry.Type.LOGIC_MODEL, "/", "Payroll");
      assertEquals(List.of(), searchAt(model, null).hits());
      assertEquals(List.of(), listed);
   }
}
