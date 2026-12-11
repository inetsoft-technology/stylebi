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
import inetsoft.uql.ColumnSelection;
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
 * Bug #82570: a column-mode selection tree must send its selection changes to the selection
 * lists and trees on the same columns. Otherwise a clear started in the tree leaves the
 * neighbour's old selection behind, and the next association selects the tree's root again,
 * so the viewsheet stays filtered.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  VSSelectionServiceTreeClearNeighborTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSSelectionServiceTreeClearNeighborTest {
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
      public MVManager mvManager() {
         return mock(MVManager.class);
      }
   }

   private Principal savedPrincipal;
   private ViewsheetSandbox box;
   private Viewsheet vs;
   private VSSelectionService service;
   private Context context;
   private boolean withC = true;
   private boolean withT2 = false;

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

   /**
    * The reported scenario: lists A, C, D and tree T (DISCOUNT > 0_10) on a rotated table.
    * Click PAID in T, then clear T: T and C are cleared and A and D are no longer narrowed.
    */
   @Test
   void clearTreeAfterClickInTree() throws Exception {
      open();
      SelectionTreeVSAssembly tree = (SelectionTreeVSAssembly) vs.getAssembly("T");
      SelectionListVSAssembly c = (SelectionListVSAssembly) vs.getAssembly("C");

      apply("T", event("PAID"));
      assertTrue(tree.getSelectionList().findValue("PAID").isSelected(), "T PAID after click");
      assertTrue(c.getSelectionList().findValue("PAID").isSelected(), "C PAID after click");
      assertNarrowedToPaid();

      apply("T", clearEvent());
      assertFalse(tree.getSelectionList().findValue("PAID").isSelected(), "T PAID after clear T");
      assertFalse(c.getSelectionList().findValue("PAID").isSelected(), "C PAID after clear T");
      assertNotNarrowed();
   }

   /**
    * Control: clearing list C after a click in T clears both.
    */
   @Test
   void clearListAfterClickInTree() throws Exception {
      open();
      SelectionTreeVSAssembly tree = (SelectionTreeVSAssembly) vs.getAssembly("T");
      SelectionListVSAssembly c = (SelectionListVSAssembly) vs.getAssembly("C");

      apply("T", event("PAID"));
      apply("C", clearEvent());
      assertFalse(tree.getSelectionList().findValue("PAID").isSelected(), "T PAID after clear C");
      assertFalse(c.getSelectionList().findValue("PAID").isSelected(), "C PAID after clear C");
      assertNotNarrowed();
   }

   /**
    * A column-mode tree with a selected node publishes its selected paths to its neighbours.
    */
   @Test
   void columnTreePublishesConditionPaths() throws Exception {
      open();
      apply("T", event("PAID"));
      Method find = VSSelectionService.class.getDeclaredMethod(
         "findConditionPaths", AssociatedSelectionVSAssembly.class);
      find.setAccessible(true);
      Map<?, ?> treePaths = (Map<?, ?>) find.invoke(service, vs.getAssembly("T"));

      assertEquals(Set.of(List.of("PAID")), treePaths.get(List.of("DISCOUNT")));
   }

   /**
    * Control: with no list on the tree's first column, clearing the tree works.
    */
   @Test
   void clearTreeWithoutNeighbour() throws Exception {
      withC = false;
      open();
      apply("T", event("PAID"));
      assertNarrowedToPaid();

      apply("T", clearEvent());
      assertNotNarrowed();
   }

   /**
    * Clearing T also clears a second tree on the same columns.
    */
   @Test
   void clearTreeClearsSecondTree() throws Exception {
      withC = false;
      withT2 = true;
      open();
      apply("T", event("PAID"));
      assertNarrowedToPaid();

      apply("T", clearEvent());
      SelectionTreeVSAssembly t2 = (SelectionTreeVSAssembly) vs.getAssembly("T2");
      assertFalse(t2.getSelectionList().findValue("PAID").isSelected(), "T2 PAID after clear T");
      assertNotNarrowed();
   }

   /**
    * A click on a child node ([PAID, true]) followed by a clear of the tree clears list C.
    */
   @Test
   void childLevelClickAndClear() throws Exception {
      withT2 = true;
      open();
      apply("T", eventPath("PAID", "true"));
      assertNarrowedToPaid();

      apply("T", clearEvent());
      SelectionListVSAssembly c = (SelectionListVSAssembly) vs.getAssembly("C");
      assertFalse(c.getSelectionList().findValue("PAID").isSelected(), "C PAID after clear");
      assertNotNarrowed();
   }

   /**
    * PAID picked in list C, then deselected in tree T: the deselect reaches C, as a deselect
    * in C reaches T.
    */
   @Test
   void deselectInTreeReachesList() throws Exception {
      open();
      apply("C", event("PAID"));
      ApplySelectionListEvent off = event("PAID");
      off.getValues().get(0).setSelected(false);

      apply("T", off);
      SelectionListVSAssembly c = (SelectionListVSAssembly) vs.getAssembly("C");
      assertFalse(c.getSelectionList().findValue("PAID").isSelected(), "C PAID after T deselect");
      assertNotNarrowed();
   }

   /**
    * A click in T must not select a deeper node of T2 that carries the same value.
    */
   @Test
   void treeClickDoesNotSelectDeeperSameValue() throws Exception {
      openDeeperSameValue();
      apply("T", event("B"));
      assertDeeperNodeNotSelected();
   }

   /**
    * A click in list C must not select a deeper node of T2 that carries the same value.
    */
   @Test
   void listClickDoesNotSelectDeeperSameValue() throws Exception {
      openDeeperSameValue();
      apply("C", event("B"));
      assertDeeperNodeNotSelected();
   }

   /**
    * Clearing T when neighbour tree T2 has a deeper node with the same value (A > B next to a
    * top-level B): the top-level B is cleared in T2 and in T.
    */
   @Test
   void treeClearWithDeeperSameValue() throws Exception {
      openDeeperSameValue();
      apply("T", event("B"));
      apply("T", clearEvent());

      assertStateEmpty("T2");
      assertStateEmpty("T");
   }

   /**
    * Clearing list C when neighbour tree T2 has a deeper node with the same value: the
    * top-level B is cleared in T2.
    */
   @Test
   void listClearWithDeeperSameValue() throws Exception {
      openDeeperSameValue();
      apply("C", event("B"));
      apply("C", clearEvent());

      assertStateEmpty("T2");
   }

   private void assertStateEmpty(String name) {
      SelectionTreeVSAssembly tree = (SelectionTreeVSAssembly) vs.getAssembly(name);
      assertEquals(0, tree.getStateCompositeSelectionValue().getSelectionList()
                      .getSelectionValueCount(),
                   name + " state not cleared: " + tree.getStateCompositeSelectionValue());
   }

   private void assertDeeperNodeNotSelected() {
      SelectionTreeVSAssembly t2 = (SelectionTreeVSAssembly) vs.getAssembly("T2");
      CompositeSelectionValue a = (CompositeSelectionValue) t2.getStateCompositeSelectionValue()
         .getSelectionList().findValue("A", false);
      assertTrue(a == null || a.getSelectionList().findValue("B", false) == null ||
                    !a.getSelectionList().findValue("B", false).isSelected(),
                 "T2 state A > B selected");
      SelectionListVSAssembly e = (SelectionListVSAssembly) vs.getAssembly("E");
      SelectionValue x = e.getSelectionList().findValue("x");
      assertEquals(0, x.getState() & SelectionValue.STATE_EXCLUDED, "E.x must stay included");
   }

   /**
    * L1 > L2 with rows (A, B, y) and (B, z, x): a top-level B and a deeper A > B. Column trees
    * T and T2 on L1 > L2, list C on L1 and list E on L3.
    */
   private void openDeeperSameValue() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly src = new EmbeddedTableAssembly(ws, "Query1");
      src.setEmbeddedData(new XEmbeddedTable(
         new String[] { XSchema.STRING, XSchema.STRING, XSchema.STRING },
         new Object[][] { { "L1", "L2", "L3" }, { "A", "B", "y" }, { "B", "z", "x" } }));
      ws.addAssembly(src);
      createViewsheet(ws, "Bug82570DeeperWS");
      list("C", "L1");
      list("E", "L3");

      for(String name : new String[] { "T", "T2" }) {
         tree(name, "L1", "L2");
      }

      createService("test/Bug82570Deeper");
   }

   /**
    * Rotated table with columns DISCOUNT, 0_00, 0_15, 0_10. Lists A (0_00), C (DISCOUNT) and
    * D (0_10), and tree T (and optionally T2) on DISCOUNT > 0_10.
    */
   private void open() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly src = new EmbeddedTableAssembly(ws, "SRC");
      src.setEmbeddedData(new XEmbeddedTable(
         new String[] { XSchema.STRING, XSchema.STRING, XSchema.STRING },
         new Object[][] { { "DISCOUNT", "CUSTOMER_ID", "PAID" },
                          { "0_00", "23", "false" }, { "0_15", "7", "true" },
                          { "0_10", "23", "true" } }));
      ws.addAssembly(src);
      RotatedTableAssembly query = new RotatedTableAssembly(ws, "Query1", src);
      ColumnSelection cols = new ColumnSelection();
      cols.addAttribute(column("DISCOUNT"));
      cols.addAttribute(column("0_00"));
      cols.addAttribute(column("0_15"));
      cols.addAttribute(column("0_10"));
      query.setColumnSelection(cols);
      ws.addAssembly(query);

      createViewsheet(ws, "Bug82570WS");
      list("A", "0_00");

      if(withC) {
         list("C", "DISCOUNT");
      }

      list("D", "0_10");

      if(withT2) {
         tree("T2", "DISCOUNT", "0_10");
      }

      tree("T", "DISCOUNT", "0_10");
      createService("test/Bug82570");
      assertNotNarrowed();
   }

   private void createViewsheet(Worksheet ws, String wsName) throws Exception {
      vs = new Viewsheet();
      Method method = Viewsheet.class.getDeclaredMethod("setBaseWorksheet", Worksheet.class);
      method.setAccessible(true);
      method.invoke(vs, ws);
      vs.setBaseEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                                     wsName, null));
   }

   private void createService(String path) throws Exception {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        path, null, Organization.getDefaultOrganizationID());
      vs.setEntry(entry);
      AssetDataCache.getCache().clearCache();
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      VSUtil.resetRuntimeValues(vs, false);
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, false, null);

      CoreLifecycleService lifecycleService = mock(CoreLifecycleService.class);
      when(lifecycleService.createList(anyBoolean(), any(), any(), any()))
         .thenAnswer(inv -> new ChangedAssemblyList());
      service = new VSSelectionService(
         lifecycleService, mock(ViewsheetService.class), mock(MaxModeAssemblyService.class),
         mock(SharedFilterService.class));
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.getViewsheet()).thenReturn(vs);
      context = Context.builder().rvs(rvs).principal(mock(Principal.class))
         .dispatcher(mock(CommandDispatcher.class)).linkUri("").build();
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

   // PAID selected in C: A (0_00) keeps "false", D (0_10) keeps "true", "23" is excluded
   private void assertNarrowedToPaid() {
      assertExcluded("A", "false", false);
      assertExcluded("A", "23", true);
      assertExcluded("D", "true", false);
      assertExcluded("D", "23", true);
   }

   private void assertNotNarrowed() {
      assertExcluded("A", "false", false);
      assertExcluded("A", "23", false);
      assertExcluded("D", "true", false);
      assertExcluded("D", "23", false);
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

   private static ApplySelectionListEvent event(String value) {
      return eventPath(value);
   }

   private static ApplySelectionListEvent eventPath(String... path) {
      ApplySelectionListEvent evt = new ApplySelectionListEvent();
      ApplySelectionListEvent.Value v = new ApplySelectionListEvent.Value();
      v.setValue(path);
      v.setSelected(true);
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
