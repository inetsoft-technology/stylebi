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
package inetsoft.web.viewsheet.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.mv.MVManager;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.*;
import inetsoft.sree.security.Organization;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.ThreadContext;
import inetsoft.web.viewsheet.event.ApplySelectionListEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82570: trees that share only leading levels, reached through the other entry points
 * that publish a tree's change to its neighbours: selectSubtree and a tree with a
 * single-selection level. A change that leaves the shared levels as they were must not clear
 * the neighbour's own deeper selection. Also pins a deep source (L1 > L2 > L3) next to a
 * tree on its first two levels.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  VSSelectionServiceTreeSharedLevelEntryTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSSelectionServiceTreeSharedLevelEntryTest {
   @Configuration
   static class TestConfig {
      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }

      @Bean
      public DataSourceRegistry dataSourceRegistry() {
         return mock(DataSourceRegistry.class);
      }

      @Bean
      public ViewsheetService viewsheetService() {
         return mock(ViewsheetService.class);
      }

      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }
   }

   private static final List<String> L1 = List.of("L1");
   private static final List<String> L1_L2 = List.of("L1", "L2");
   private static final List<String> L1_L3 = List.of("L1", "L3");

   private Principal savedPrincipal;
   private ViewsheetSandbox box;
   private Viewsheet vs;
   private VSSelectionService service;
   private Context context;

   @BeforeEach
   void saveContextPrincipal() {
      savedPrincipal = ThreadContext.getContextPrincipal();
   }

   @AfterEach
   void tearDown() {
      if(box != null) {
         box.dispose();
         box = null;
      }

      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   /** selectSubtree on P in T (P > x, P > y) keeps T2's own P > m. */
   @Test
   void subtreeSelectInTKeepsT2Child() throws Exception {
      open(true, false);
      apply("T2", select("P", "m"));
      subtree("T", true, "P");
      assertPaths("T", Map.of(L1_L2, Set.of(List.of("P", "x"), List.of("P", "y"))));
      assertPaths("T2", Map.of(L1_L3, Set.of(List.of("P", "m"))));
      assertPaths("C", Map.of(L1, Set.of(List.of("P"))));
      assertExcluded("LN", "n", true);

      // deselecting the P subtree removes the shared value from every neighbour
      subtree("T", false, "P");
      assertPaths("T", Map.of());
      assertPaths("T2", Map.of());
      assertPaths("C", Map.of());
   }

   /**
    * Deep source T4 (L1 > L2 > L3) next to T (L1 > L2): deselecting P > x > n while
    * P > x > m stays leaves the shared [L1, L2] level as it was, so T keeps P > x.
    */
   @Test
   void deepSourceKeepsSharedSecondLevel() throws Exception {
      open(false, false, true);
      apply("T4", select("P", "x", "m"));
      apply("T4", select("P", "x", "n"));
      assertPaths("T", Map.of(L1_L2, Set.of(List.of("P", "x"))));

      apply("T4", deselect("P", "x", "n"));
      assertPaths("T4", Map.of(List.of("L1", "L2", "L3"), Set.of(List.of("P", "x", "m"))));
      assertPaths("T", Map.of(L1_L2, Set.of(List.of("P", "x"))));

      // the last child deselected leaves P > x selected in T4, and T mirrors it
      apply("T4", deselect("P", "x", "m"));
      assertPaths("T4", Map.of(L1_L2, Set.of(List.of("P", "x"))));
      assertPaths("T", Map.of(L1_L2, Set.of(List.of("P", "x"))));

      // clearing T4 clears T
      apply("T4", clearEvent());
      assertPaths("T", Map.of());
   }

   /**
    * T with single selection on its second level: P > x then P > y replaces x with y and
    * keeps P, so T2 keeps P > m.
    */
   @Test
   void singleSelectionLevelKeepsT2Child() throws Exception {
      open(false, false);
      SelectionTreeVSAssembly t = (SelectionTreeVSAssembly) vs.getAssembly("T");
      t.getSelectionTreeInfo().addSingleSelectionLevel(1);
      t.getSelectionTreeInfo().setSingleSelectionValue(true);
      apply("T2", select("P", "m"));
      apply("T", select("P", "x"));
      apply("T", select("P", "y"));
      assertPaths("T", Map.of(L1_L2, Set.of(List.of("P", "y"))));
      assertPaths("T2", Map.of(L1_L3, Set.of(List.of("P", "m"))));
   }

   private void subtree(String name, boolean selected, String... path) throws Exception {
      ViewsheetService vss = ViewsheetService.getInstance();
      RuntimeViewsheet rvs = context.rvs();
      when(vss.getViewsheet(eq("rid"), any())).thenReturn(rvs);
      service.selectSubtree("rid", name, event(selected, path), context.principal(),
                            mock(CommandDispatcher.class), "");
   }

   /**
    * Rows (L1, L2, L3): (P, x, m), (P, x, n), (P, y, m), (Q, z, m). Trees T (L1 > L2) and
    * T2 (L1 > L3), optionally list C on L1 and tree T3 (L1 > L2), and list LN on L3.
    */
   private void open(boolean withC, boolean withT3) throws Exception {
      open(withC, withT3, false);
   }

   private void open(boolean withC, boolean withT3, boolean withT4) throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly src = new EmbeddedTableAssembly(ws, "Query1");
      src.setEmbeddedData(new XEmbeddedTable(
         new String[] { XSchema.STRING, XSchema.STRING, XSchema.STRING },
         new Object[][] { { "L1", "L2", "L3" }, { "P", "x", "m" }, { "P", "x", "n" },
                          { "P", "y", "m" }, { "Q", "z", "m" } }));
      ws.addAssembly(src);

      vs = new Viewsheet();
      Method method = Viewsheet.class.getDeclaredMethod("setBaseWorksheet", Worksheet.class);
      method.setAccessible(true);
      method.invoke(vs, ws);
      vs.setBaseEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                                     "Bug82570SharedWS", null));

      list("LN", "L3");

      if(withC) {
         list("C", "L1");
      }

      tree("T", "L1", "L2");
      tree("T2", "L1", "L3");

      if(withT3) {
         tree("T3", "L1", "L2");
      }

      if(withT4) {
         SelectionTreeVSAssembly t4 = new SelectionTreeVSAssembly(vs, "T4");
         t4.setTableName("Query1");
         t4.setDataRefs(new DataRef[] { column("L1"), column("L2"), column("L3") });
         vs.addAssembly(t4);
      }

      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "test/Bug82570Shared", null,
                                        Organization.getDefaultOrganizationID());
      vs.setEntry(entry);
      AssetDataCache.getCache().clearCache();
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      VSUtil.resetRuntimeValues(vs, false);
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, false, null);

      CoreLifecycleService lifecycleService = mock(CoreLifecycleService.class);
      when(lifecycleService.createList(anyBoolean(), any(), any(), any()))
         .thenAnswer(inv -> new ChangedAssemblyList());
      service = new VSSelectionService(
         lifecycleService, ViewsheetService.getInstance(), mock(MaxModeAssemblyService.class),
         mock(SharedFilterService.class));
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.getViewsheet()).thenReturn(vs);
      context = Context.builder().rvs(rvs).principal(mock(Principal.class))
         .dispatcher(mock(CommandDispatcher.class)).linkUri("").build();
      assertExcluded("LN", "n", false);
   }

   private void apply(String name, ApplySelectionListEvent event) throws Exception {
      Method apply = VSSelectionService.class.getDeclaredMethod(
         "applySelection", SelectionVSAssembly.class, ApplySelectionListEvent.class,
         Context.class);
      apply.setAccessible(true);

      try {
         apply.invoke(service, vs.getAssembly(name), event, context);
      }
      catch(InvocationTargetException e) {
         throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
      }
   }

   private void assertPaths(String name, Map<List<String>, Set<List<String>>> expected)
      throws Exception
   {
      Method find = VSSelectionService.class.getDeclaredMethod(
         "findConditionPaths", AssociatedSelectionVSAssembly.class);
      find.setAccessible(true);
      Object actual = find.invoke(service, vs.getAssembly(name));
      assertEquals(expected, actual, name + " selected paths");
   }

   private void assertExcluded(String name, String value, boolean excluded) {
      SelectionList list = ((SelectionListVSAssembly) vs.getAssembly(name)).getSelectionList();
      assertNotNull(list, name + " has no values");
      SelectionValue svalue = list.findValue(value);
      assertNotNull(svalue, name + " has no value " + value);
      assertEquals(excluded, (svalue.getState() & SelectionValue.STATE_EXCLUDED) != 0,
                   name + "." + value + " state " + svalue.getState());
   }

   private static ApplySelectionListEvent clearEvent() {
      ApplySelectionListEvent evt = new ApplySelectionListEvent();
      evt.setValues(null);
      evt.setType(ApplySelectionListEvent.Type.APPLY);
      return evt;
   }

   private static ApplySelectionListEvent select(String... path) {
      return event(true, path);
   }

   private static ApplySelectionListEvent deselect(String... path) {
      return event(false, path);
   }

   private static ApplySelectionListEvent event(boolean selected, String... path) {
      ApplySelectionListEvent evt = new ApplySelectionListEvent();
      ApplySelectionListEvent.Value v = new ApplySelectionListEvent.Value();
      v.setValue(path);
      v.setSelected(selected);
      evt.setValues(new ArrayList<>(List.of(v)));
      return evt;
   }

   private static ColumnRef column(String name) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
      ref.setDataType(XSchema.STRING);
      return ref;
   }

   private void list(String name, String col) {
      SelectionListVSAssembly assembly = new SelectionListVSAssembly(vs, name);
      assembly.setTableName("Query1");
      assembly.setDataRef(column(col));
      vs.addAssembly(assembly);
   }

   private void tree(String name, String level1, String level2) {
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(vs, name);
      tree.setTableName("Query1");
      tree.setDataRefs(new DataRef[] { column(level1), column(level2) });
      vs.addAssembly(tree);
   }
}
