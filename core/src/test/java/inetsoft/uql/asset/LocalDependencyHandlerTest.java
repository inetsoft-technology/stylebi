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
package inetsoft.uql.asset;

/*
 * General-purpose test file for LocalDependencyHandler. Add further scenarios for this class here
 * rather than creating new per-scenario test classes -- keep each scenario's own rationale in a
 * comment block right above its test method(s), the way the logical model scenario below does, so
 * the file-level comment doesn't have to be rewritten every time a new scenario is added.
 */

import inetsoft.report.BaseLayout;
import inetsoft.report.CellBinding;
import inetsoft.report.LibManager;
import inetsoft.report.LibManagerProvider;
import inetsoft.report.TableCellBinding;
import inetsoft.report.TableLayout;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.storage.KeyValueStorageManager;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.XDataSource;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.sync.DependenciesInfo;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.asset.sync.DependencyStorageServiceTestAccess;
import inetsoft.uql.asset.sync.RenameTransformObject;
import inetsoft.uql.erm.XEntity;
import inetsoft.uql.erm.XLogicalModel;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.CalcTableVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.rmi.RemoteException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  LocalDependencyHandlerTest.TestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LocalDependencyHandlerTest {
   /*
    * DependencyStorageService is a @Service picked up by component scan in production, so it is not
    * in the test context. The handler reaches it through the static
    * DependencyStorageService.getInstance() -> ConfigurationContext.getSpringBean(), which throws
    * when the bean is missing -- and the handler swallows that, silently writing nothing.
    */
   @Configuration
   static class TestConfiguration {
      @Bean
      public DependencyStorageService dependencyStorageService() {
         return mock(DependencyStorageService.class);
      }

      @Bean
      public DataSourceRegistry dataSourceRegistry() {
         return mock(DataSourceRegistry.class);
      }
   }

   @BeforeEach
   void setUp() {
      // the context is cached across test methods, so drop the previous method's stubbing
      reset(dependencyStorageService, dataSourceRegistry);
      repository = mock(XRepository.class);
      handler = new LocalDependencyHandler(repository);
      dataSources.clear();
   }

   @AfterEach
   void tearDown() {
      ThreadContext.setContextPrincipal(null);
   }

   /*
    * Bug #75816: an extended (child) logical model was registered under the flat
    * "datasource/extended name" path, the same form a base model uses. Extended names come from
    * additional connections and can collide with a base model's name, so the edge could be
    * attributed to -- and later deleted from -- the wrong model. Extended models are identified by
    * the three-segment "datasource/base name/extended name" path instead, matching what the delete
    * paths clean up (RepositoryObjectService.deleteNodes(), LogicalModelService.removeModel()).
    *
    * The key side is unchanged: XLogicalModel.getPartition() returns the base model's partition for
    * an extended model, so both register under the base physical view.
    */
   @Test
   void baseLogicalModelIsRegisteredUnderItsOwnName() throws Exception {
      handler.updateModelDependencies(logicalModel(null), true);

      assertEquals(List.of(identifier(AssetEntry.Type.LOGIC_MODEL, LOGICAL_MODEL_NAME)),
                   capturedDependencies(identifier(AssetEntry.Type.PARTITION,
                                                   PHYSICAL_VIEW_NAME)));
   }

   @Test
   void extendedLogicalModelIsQualifiedByItsBaseModel() throws Exception {
      handler.updateModelDependencies(logicalModel(LOGICAL_MODEL_NAME), true);

      assertEquals(List.of(identifier(AssetEntry.Type.LOGIC_MODEL,
                                      LOGICAL_MODEL_NAME + "/" + EXTENDED_NAME)),
                   capturedDependencies(identifier(AssetEntry.Type.PARTITION,
                                                   PHYSICAL_VIEW_NAME)));
   }

   /*
    * Removal has to name the extended model exactly the way registration did, otherwise the rename
    * path leaves a stale edge behind.
    */
   @Test
   void removingAnExtendedLogicalModelUsesTheSameQualifiedName() throws Exception {
      DependenciesInfo stored = new DependenciesInfo();
      AssetEntry extended = new AssetEntry(
         AssetRepository.QUERY_SCOPE, AssetEntry.Type.LOGIC_MODEL,
         DATA_SOURCE + "/" + LOGICAL_MODEL_NAME + "/" + EXTENDED_NAME, null);
      stored.setDependencies(new ArrayList<>(List.of(extended)));
      when(dependencyStorageService.get(identifier(AssetEntry.Type.PARTITION, PHYSICAL_VIEW_NAME)))
         .thenReturn(stored);

      handler.updateModelDependencies(logicalModel(LOGICAL_MODEL_NAME), false);

      assertTrue(capturedDependencies(identifier(AssetEntry.Type.PARTITION, PHYSICAL_VIEW_NAME))
                    .isEmpty(),
                 "the extended model should no longer depend on the physical view");
   }

   /*
    * Bug #76765 (SSL-002): updateScriptDependencies scans a script's text for "identifier("
    * shapes with no awareness of whether that is a call site or the scanned function's own
    * declaration header. Updating a library function's own body -- which necessarily still
    * contains "function <name>(" -- made the function look like a caller of itself, so it was
    * recorded as its own dependent and later listed as a reason it could not be deleted. The fix
    * skips recording when the matched identifier resolves to the same AssetEntry as the entry
    * being scanned; genuine references to other functions must keep working.
    */
   @Test
   void updateScriptDependencies_doesNotRecordAFunctionAsItsOwnDependent() throws Exception {
      ThreadContext.setContextPrincipal(mockPrincipal());
      LibManager manager = mock(LibManager.class);
      when(manager.findScriptName(anyString())).thenAnswer(
         invocation -> invocation.getArgument(0));
      AssetEntry selfEntry = scriptEntry(SCRIPT_NAME);

      try(MockedStatic<LibManagerProvider> provider = mockStatic(LibManagerProvider.class)) {
         LibManagerProvider libManagerProvider = mock(LibManagerProvider.class);
         provider.when(LibManagerProvider::getInstance).thenReturn(libManagerProvider);
         when(libManagerProvider.getManager()).thenReturn(manager);

         handler.updateScriptDependencies(
            "function " + SCRIPT_NAME + "(value) { return value; }", selfEntry, true, false);
      }

      verify(dependencyStorageService, never()).put(eq(selfEntry.toIdentifier()), any());
   }

   @Test
   void updateScriptDependencies_stillRecordsAGenuineReferenceToAnotherFunction() throws Exception {
      ThreadContext.setContextPrincipal(mockPrincipal());
      LibManager manager = mock(LibManager.class);
      when(manager.findScriptName(anyString())).thenAnswer(
         invocation -> invocation.getArgument(0));
      AssetEntry selfEntry = scriptEntry(SCRIPT_NAME);
      AssetEntry helperEntry = scriptEntry(HELPER_SCRIPT_NAME);

      try(MockedStatic<LibManagerProvider> provider = mockStatic(LibManagerProvider.class)) {
         LibManagerProvider libManagerProvider = mock(LibManagerProvider.class);
         provider.when(LibManagerProvider::getInstance).thenReturn(libManagerProvider);
         when(libManagerProvider.getManager()).thenReturn(manager);

         handler.updateScriptDependencies(
            "function " + SCRIPT_NAME + "(value) { return " + HELPER_SCRIPT_NAME + "(value); }",
            selfEntry, true, false);
      }

      assertEquals(List.of(selfEntry.toIdentifier()),
                   capturedDependencies(helperEntry.toIdentifier()).stream()
                      .toList());
   }

   /*
    * Bug #78583: the SSL-002 self-skip above also ran on the remove pass (add=false, the old
    * text's pass of an update), so a self edge written before that fix could never be removed.
    * The skip now applies only when adding; the remove pass drops the stale self edge and keeps a
    * real caller's edge.
    */
   @Test
   void updateScriptDependencies_removePassDropsAStaleSelfEdgeButKeepsRealCallers()
      throws Exception
   {
      ThreadContext.setContextPrincipal(mockPrincipal());
      LibManager manager = mock(LibManager.class);
      when(manager.findScriptName(anyString())).thenAnswer(
         invocation -> invocation.getArgument(0));
      AssetEntry selfEntry = scriptEntry(SCRIPT_NAME);
      AssetEntry callerEntry = scriptEntry(HELPER_SCRIPT_NAME);
      DependenciesInfo seeded = new DependenciesInfo();
      seeded.setDependencies(new ArrayList<>(List.of(selfEntry, callerEntry)));
      when(dependencyStorageService.get(anyString())).thenReturn(seeded);

      try(MockedStatic<LibManagerProvider> provider = mockStatic(LibManagerProvider.class)) {
         LibManagerProvider libManagerProvider = mock(LibManagerProvider.class);
         provider.when(LibManagerProvider::getInstance).thenReturn(libManagerProvider);
         when(libManagerProvider.getManager()).thenReturn(manager);

         handler.updateScriptDependencies(
            "function " + SCRIPT_NAME + "(value) { return value; }", selfEntry, false, false);
      }

      ArgumentCaptor<RenameTransformObject> captor =
         ArgumentCaptor.forClass(RenameTransformObject.class);
      verify(dependencyStorageService).put(anyString(), captor.capture());
      assertEquals(List.of(callerEntry.toIdentifier()),
                   ((DependenciesInfo) captor.getValue()).getDependencies().stream()
                      .map(asset -> ((AssetEntry) asset).toIdentifier())
                      .toList());
   }

   /*
    * Bug #79718: a viewsheet that calls a library function only from its onInit or onLoad script
    * was not recorded as a dependent of the function, so renaming the function never visited it.
    */
   @Test
   void viewsheetOnInitAndOnLoadAreRegisteredAsDependentsOfTheFunctions() throws Exception {
      ThreadContext.setContextPrincipal(mockPrincipal());
      LibManager manager = mock(LibManager.class);
      when(manager.findScriptName(anyString())).thenAnswer(
         invocation -> invocation.getArgument(0));
      AssetEntry sheet = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "79718/vs", null);
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setOnInit(SCRIPT_NAME + "(1);");
      vs.getViewsheetInfo().setOnLoad(HELPER_SCRIPT_NAME + "(2);");

      try(MockedStatic<LibManagerProvider> provider = mockStatic(LibManagerProvider.class)) {
         LibManagerProvider libManagerProvider = mock(LibManagerProvider.class);
         provider.when(LibManagerProvider::getInstance).thenReturn(libManagerProvider);
         when(libManagerProvider.getManager()).thenReturn(manager);

         handler.updateSheetDependencies(vs, sheet, true, false);
      }

      assertEquals(List.of(sheet.toIdentifier()),
                   capturedDependencies(scriptEntry(SCRIPT_NAME).toIdentifier()));
      assertEquals(List.of(sheet.toIdentifier()),
                   capturedDependencies(scriptEntry(HELPER_SCRIPT_NAME).toIdentifier()));
   }

   /**
    * Bug #80071: a viewsheet that calls a library function only from a calc table formula cell
    * was not recorded as a dependent of the function, so renaming or deleting it never saw it.
    */
   @Test
   void calcTableFormulaCellIsRegisteredAsDependentOfTheFunction() throws Exception {
      ThreadContext.setContextPrincipal(mockPrincipal());
      LibManager manager = mock(LibManager.class);
      when(manager.findScriptName(anyString())).thenAnswer(
         invocation -> invocation.getArgument(0));
      AssetEntry sheet = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "80071/vs", null);
      TableLayout layout = new TableLayout();
      layout.setColCount(2);
      BaseLayout.Region region = layout.new Region();
      region.setRowCount(1);
      layout.addRegion(new DefaultTableLens(new Object[][] { { "A" }, { 1 } })
                          .getDescriptor().getRowDataPath(0), region);
      layout.setCellBinding(0, 0, new TableCellBinding(
         CellBinding.BIND_FORMULA, SCRIPT_NAME + "(field['x'])"));
      // a text cell is not script
      layout.setCellBinding(0, 1, new TableCellBinding(
         CellBinding.BIND_TEXT, HELPER_SCRIPT_NAME + "(2)"));
      Viewsheet vs = new Viewsheet();
      CalcTableVSAssembly calc = new CalcTableVSAssembly(vs, "CalcTable1");
      calc.setTableLayout(layout);
      vs.addAssembly(calc);

      try(MockedStatic<LibManagerProvider> provider = mockStatic(LibManagerProvider.class)) {
         LibManagerProvider libManagerProvider = mock(LibManagerProvider.class);
         provider.when(LibManagerProvider::getInstance).thenReturn(libManagerProvider);
         when(libManagerProvider.getManager()).thenReturn(manager);

         handler.updateSheetDependencies(vs, sheet, true, false);
      }

      assertEquals(List.of(sheet.toIdentifier()),
                   capturedDependencies(scriptEntry(SCRIPT_NAME).toIdentifier()));
      verify(dependencyStorageService, never())
         .put(eq(scriptEntry(HELPER_SCRIPT_NAME).toIdentifier()), any());
   }

   private AssetEntry scriptEntry(String name) {
      return new AssetEntry(AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.SCRIPT, name, null);
   }

   /** AssetEntry/OrganizationManager require an {@link XPrincipal}, not a plain Principal mock. */
   private XPrincipal mockPrincipal() {
      XPrincipal principal = mock(XPrincipal.class);
      when(principal.getName()).thenReturn("testUser");
      return principal;
   }

   /*
    * Bug #78034: updateWorksheetDependencies() returned from the whole method when it met a bound
    * or attached assembly with no source, such as a variable assembly without a table/query choice
    * source. Every assembly after it was never indexed, so a worksheet holding a variable before a
    * mirror of another worksheet was missing from that worksheet's reverse dependencies. Saving
    * runs the same loop with add=false for the old sheet, so removal stopped there as well.
    */
   @Test
   void assemblyAfterASourcelessVariableIsStillIndexed() throws Exception {
      handler.updateSheetDependencies(worksheetWithVariableBeforeMirror(), worksheet("W2"), true);

      assertEquals(List.of(worksheet("W2").toIdentifier()),
                   capturedDependencies(worksheet("W1").toIdentifier()));
   }

   @Test
   void assemblyAfterASourcelessVariableIsStillRemoved() throws Exception {
      DependenciesInfo stored = new DependenciesInfo();
      stored.setDependencies(new ArrayList<>(List.of(worksheet("W2"))));
      when(dependencyStorageService.get(worksheet("W1").toIdentifier())).thenReturn(stored);

      handler.updateSheetDependencies(worksheetWithVariableBeforeMirror(), worksheet("W2"), false);

      assertTrue(capturedDependencies(worksheet("W1").toIdentifier()).isEmpty(),
                 "W2 should no longer depend on W1");
   }

   /**
    * Creates a worksheet holding a variable assembly with no source followed by an outer mirror of
    * worksheet "W1".
    */
   private Worksheet worksheetWithVariableBeforeMirror() {
      VariableAssembly variable = mock(VariableAssembly.class);
      MirrorTableAssembly mirror = mock(MirrorTableAssembly.class);
      when(mirror.isOuterMirror()).thenReturn(true);
      when(mirror.getEntry()).thenReturn(worksheet("W1"));
      when(mirror.getColumnSelection(false)).thenReturn(new ColumnSelection());

      Worksheet ws = mock(Worksheet.class);
      when(ws.getAssemblies()).thenReturn(new Assembly[] { variable, mirror });
      return ws;
   }

   /*
    * Bug #79060: updateWorksheetDependencies() recorded the worksheet -> worksheet edge only for an
    * outer MirrorTableAssembly. The variable, named group, condition and date range mirrors also
    * implement MirrorAssembly and are created with the mirrored worksheet's entry, and
    * Worksheet.getOuterDependents() already walks all of them, but the reverse index never got
    * their edge. A rename or move of the source worksheet then never reached the mirroring
    * worksheet. The cause varies with the mirror type (every MirrorAssembly implementor); only the
    * index writer was narrower than the worksheet model.
    */
   @Test
   void outerVariableMirrorIsIndexed() throws Exception {
      assertMirrorIndexed(MirrorKind.VARIABLE);
   }

   @Test
   void outerNamedGroupMirrorIsIndexed() throws Exception {
      assertMirrorIndexed(MirrorKind.NAMED_GROUP);
   }

   @Test
   void outerConditionMirrorIsIndexed() throws Exception {
      assertMirrorIndexed(MirrorKind.CONDITION);
   }

   @Test
   void outerDateRangeMirrorIsIndexed() throws Exception {
      assertMirrorIndexed(MirrorKind.DATE_RANGE);
   }

   @Test
   void outerTableMirrorIsStillIndexed() throws Exception {
      assertMirrorIndexed(MirrorKind.TABLE);
   }

   @Test
   void outerMirrorsAreRemovedForEveryType() throws Exception {
      for(MirrorKind kind : MirrorKind.values()) {
         reset(dependencyStorageService);
         DependenciesInfo stored = new DependenciesInfo();
         stored.setDependencies(new ArrayList<>(List.of(worksheet("W2"))));
         when(dependencyStorageService.get(worksheet("W1").toIdentifier())).thenReturn(stored);

         handler.updateSheetDependencies(worksheetWithMirror(kind, true), worksheet("W2"), false);

         assertTrue(capturedDependencies(worksheet("W1").toIdentifier()).isEmpty(),
                    kind + ": W2 should no longer depend on W1");
      }
   }

   @Test
   void innerMirrorIsNotIndexed() throws Exception {
      handler.updateSheetDependencies(worksheetWithMirror(MirrorKind.VARIABLE, false),
                                      worksheet("W2"), true);

      verify(dependencyStorageService, never()).put(eq(worksheet("W1").toIdentifier()), any());
   }

   @Test
   void outerMirrorWithoutAnEntryIsSkipped() throws Exception {
      MirrorVariableAssembly mirror = mock(MirrorVariableAssembly.class);
      when(mirror.isOuterMirror()).thenReturn(true);
      when(mirror.getEntry()).thenReturn(null);
      Worksheet ws = mock(Worksheet.class);
      when(ws.getAssemblies()).thenReturn(new Assembly[] { mirror });

      handler.updateSheetDependencies(ws, worksheet("W2"), true);

      verify(dependencyStorageService, never()).put(any(), any());
   }

   private void assertMirrorIndexed(MirrorKind kind) throws Exception {
      Worksheet ws = worksheetWithMirror(kind, true);
      // the writer must agree with the model walk it was narrower than
      assertEquals(List.of(worksheet("W1")), List.of(ws.getOuterDependents()));

      handler.updateSheetDependencies(ws, worksheet("W2"), true);

      assertEquals(List.of(worksheet("W2").toIdentifier()),
                   capturedDependencies(worksheet("W1").toIdentifier()));
   }

   private enum MirrorKind { VARIABLE, NAMED_GROUP, CONDITION, DATE_RANGE, TABLE }

   /**
    * Creates a worksheet holding one mirror of worksheet "W1" of the given kind, built from the
    * real mirror class over a real base assembly (the table mirror is a mock, as above).
    */
   private Worksheet worksheetWithMirror(MirrorKind kind, boolean outer) {
      Worksheet src = new Worksheet();
      Worksheet ws = new Worksheet();
      AssetEntry entry = worksheet("W1");
      WSAssembly mirror;

      switch(kind) {
      case VARIABLE:
         DefaultVariableAssembly variable = new DefaultVariableAssembly(src, "var");
         variable.setVariable(new AssetVariable());
         mirror = new MirrorVariableAssembly(ws, "mirrorVar", entry, outer, variable);
         break;
      case NAMED_GROUP:
         mirror = new MirrorNamedGroupAssembly(
            ws, "mirrorGroup", entry, outer, new DefaultNamedGroupAssembly(src, "group"));
         break;
      case CONDITION:
         mirror = new MirrorConditionAssembly(
            ws, "mirrorCondition", entry, outer, new DefaultConditionAssembly(src, "cond"));
         break;
      case DATE_RANGE:
         mirror = new MirrorDateRangeAssembly(
            ws, "mirrorRange", entry, outer, new DefaultDateRangeAssembly(src, "range"));
         break;
      default:
         MirrorTableAssembly table = mock(MirrorTableAssembly.class);
         when(table.isOuterMirror()).thenReturn(outer);
         when(table.getEntry()).thenReturn(entry);
         when(table.getColumnSelection(false)).thenReturn(new ColumnSelection());
         Worksheet mocked = mock(Worksheet.class);
         when(mocked.getAssemblies()).thenReturn(new Assembly[] { table });
         when(mocked.getOuterDependents()).thenReturn(new AssetEntry[] { entry });
         return mocked;
      }

      ws.addAssembly(mirror);
      return ws;
   }

   private AssetEntry worksheet(String name) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, name, null);
   }

   /**
    * Creates a logical model bound to {@link #PHYSICAL_VIEW_NAME}.
    *
    * @param baseName the name of the base model, or {@code null} for a base model.
    */
   private XLogicalModel logicalModel(String baseName) {
      XLogicalModel model = mock(XLogicalModel.class);
      when(model.getDataSource()).thenReturn(DATA_SOURCE);
      when(model.getPartition()).thenReturn(PHYSICAL_VIEW_NAME);
      when(model.getEntities()).thenReturn(Collections.enumeration(List.<XEntity>of()));

      if(baseName == null) {
         when(model.getName()).thenReturn(LOGICAL_MODEL_NAME);
      }
      else {
         XLogicalModel base = mock(XLogicalModel.class);
         when(base.getName()).thenReturn(baseName);
         when(model.getName()).thenReturn(EXTENDED_NAME);
         when(model.getBaseModel()).thenReturn(base);
      }

      return model;
   }

   /*
    * Bug #80472: deleteDependencies() visits every key of the dependency store and used to rewrite
    * each one that has dependents, even when the deleted asset is not among them. Only keys that
    * actually list the deleted asset should be written.
    */
   @Test
   void deleteDependenciesOnlyWritesKeysThatListTheEntry() throws Exception {
      AssetEntry deleted = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "deleted", null);
      AssetEntry other = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "other", null);
      DependenciesInfo listing = new DependenciesInfo();
      listing.setDependencies(new ArrayList<>(List.of(deleted, other)));
      DependenciesInfo unrelated = new DependenciesInfo();
      unrelated.setDependencies(new ArrayList<>(List.of(other)));
      when(dependencyStorageService.getKeys(any())).thenReturn(java.util.Set.of("A", "B"));
      when(dependencyStorageService.get("A")).thenReturn(listing);
      when(dependencyStorageService.get("B")).thenReturn(unrelated);

      handler.deleteDependencies(deleted);

      verify(dependencyStorageService).put(eq("A"), any());
      verify(dependencyStorageService, never()).put(eq("B"), any());
      assertEquals(List.of(other), listing.getDependencies());
      assertEquals(List.of(other), unrelated.getDependencies());
   }

   /*
    * Bug #81546: renaming a folder updated the dependency store once per renamed sheet, each time
    * scanning every key (N sheets x K keys reads). The batch overload rewrites the store in a
    * single pass: one key listing, one read per key, one write per changed key.
    */
   @Test
   void batchRenameScansTheDependencyStoreOnce() throws Exception {
      int sheets = 20;
      int keys = 200;
      Map<AssetObject, AssetObject> renames = new LinkedHashMap<>();

      for(int i = 0; i < sheets; i++) {
         renames.put(sheet("old" + i), sheet("new" + i));
      }

      Set<String> keyNames = new LinkedHashSet<>();
      DependenciesInfo[] infos = new DependenciesInfo[keys];

      for(int k = 0; k < keys; k++) {
         String name = "K" + k;
         keyNames.add(name);
         infos[k] = new DependenciesInfo();
         // even keys list one renamed sheet, odd keys list none; key 0 lists several
         List<AssetObject> list = new ArrayList<>(List.of(sheet("untouched")));

         if(k == 0) {
            list.add(sheet("old1"));
            list.add(sheet("old2"));
            list.add(sheet("old3"));
         }
         else if(k % 2 == 0) {
            list.add(sheet("old" + (k % sheets)));
         }

         infos[k].setDependencies(list);
         when(dependencyStorageService.get(name)).thenReturn(infos[k]);
      }

      when(dependencyStorageService.getKeys(any())).thenReturn(keyNames);

      handler.updateDependencies(renames);

      verify(dependencyStorageService, times(1)).getKeys(any());
      verify(dependencyStorageService, times(keys)).get(anyString());
      verify(dependencyStorageService, times(keys / 2)).put(anyString(), any());
      verify(dependencyStorageService, never()).put(eq("K1"), any());
      assertEquals(List.of(sheet("untouched"), sheet("new1"), sheet("new2"), sheet("new3")),
                   infos[0].getDependencies());
   }

   // a key that lists several renamed sheets is written once with all of them replaced
   @Test
   void batchRenameWritesAKeyOnceForSeveralSheets() throws Exception {
      DependenciesInfo info = new DependenciesInfo();
      info.setDependencies(new ArrayList<>(List.of(sheet("a"), sheet("b"))));
      info.setEmbedDependencies(new ArrayList<>(List.of(sheet("a"))));
      when(dependencyStorageService.getKeys(any())).thenReturn(Set.of("K"));
      when(dependencyStorageService.get("K")).thenReturn(info);

      handler.updateDependencies(Map.of(sheet("a"), sheet("a2"), sheet("b"), sheet("b2")));

      verify(dependencyStorageService, times(1)).put(eq("K"), any());
      assertEquals(List.of(sheet("a2"), sheet("b2")), info.getDependencies());
      assertEquals(List.of(sheet("a2")), info.getEmbedDependencies());
   }

   // an overlapping map (a -> b, b -> c) replaces each element once, by its original identifier
   @Test
   void batchRenameDoesNotChainOverlappingRenames() throws Exception {
      DependenciesInfo info = new DependenciesInfo();
      info.setDependencies(new ArrayList<>(List.of(sheet("a"), sheet("b"))));
      when(dependencyStorageService.getKeys(any())).thenReturn(Set.of("K"));
      when(dependencyStorageService.get("K")).thenReturn(info);

      handler.updateDependencies(Map.of(sheet("a"), sheet("b"), sheet("b"), sheet("c")));

      assertEquals(List.of(sheet("b"), sheet("c")), info.getDependencies());
   }

   // the single pair method behaves as before: it replaces the entry and writes only that key
   @Test
   void singleRenameStillReplacesTheEntry() throws Exception {
      DependenciesInfo listing = new DependenciesInfo();
      listing.setDependencies(new ArrayList<>(List.of(sheet("a"))));
      DependenciesInfo unrelated = new DependenciesInfo();
      unrelated.setDependencies(new ArrayList<>(List.of(sheet("z"))));
      when(dependencyStorageService.getKeys(any())).thenReturn(Set.of("A", "B"));
      when(dependencyStorageService.get("A")).thenReturn(listing);
      when(dependencyStorageService.get("B")).thenReturn(unrelated);

      handler.updateDependencies(sheet("a"), sheet("a2"));

      verify(dependencyStorageService).put(eq("A"), any());
      verify(dependencyStorageService, never()).put(eq("B"), any());
      assertEquals(List.of(sheet("a2")), listing.getDependencies());
   }

   private AssetEntry sheet(String name) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, name, null);
   }

   private String identifier(AssetEntry.Type type, String name) {
      return new AssetEntry(AssetRepository.QUERY_SCOPE, type, DATA_SOURCE + "/" + name, null)
         .toIdentifier();
   }

   /**
    * @return the identifiers of the assets stored as dependents of the given key.
    */
   private List<String> capturedDependencies(String key) throws Exception {
      ArgumentCaptor<RenameTransformObject> captor =
         ArgumentCaptor.forClass(RenameTransformObject.class);
      verify(dependencyStorageService).put(eq(key), captor.capture());

      return ((DependenciesInfo) captor.getValue()).getDependencies().stream()
         .map(asset -> ((AssetEntry) asset).toIdentifier())
         .toList();
   }

   private LocalDependencyHandler handler;
   @Autowired private DependencyStorageService dependencyStorageService;

   private static final String DATA_SOURCE = "Derby Embedded";
   private static final String PHYSICAL_VIEW_NAME = "physicalView";
   private static final String LOGICAL_MODEL_NAME = "logicalModel";
   private static final String EXTENDED_NAME = "additionalConnection";
   private static final String SCRIPT_NAME = "formatShortDollar";
   /*
    * Bug #85472: a save removed the sheet from the lists of its data sources and added it again,
    * writing the data source once per table each time, and every write queued behind a running
    * storage export. A data source is now written at most once per save, and only if its list
    * really changes.
    */
   @Test
   void unchangedResaveDoesNotWriteTheDataSource() throws Exception {
      AssetEntry ws = worksheetEntry();
      storeDataSource("a", ws);

      handler.updateSheetDependencies(tables("a", "a", "a"), tables("a", "a", "a"), ws, false);

      assertDataSourceWrites(0);
      assertEquals(Set.of(ws), outers("a"));
   }

   @Test
   void dataSourceMissingTheSheetIsHealed() throws Exception {
      AssetEntry ws = worksheetEntry();
      storeDataSource("a");

      handler.updateSheetDependencies(tables("a", "a"), tables("a", "a"), ws, false);

      assertDataSourceWrites(1);
      assertEquals(Set.of(ws), outers("a"));
   }

   @Test
   void firstSaveAndDeleteWriteTheDataSourceOnce() throws Exception {
      AssetEntry ws = worksheetEntry();
      storeDataSource("a");

      handler.updateSheetDependencies(tables("a", "a", "a"), null, ws, false);

      assertDataSourceWrites(1);
      assertEquals(Set.of(ws), outers("a"));

      handler.updateSheetDependencies(tables("a", "a", "a"), ws, false);

      assertDataSourceWrites(2);
      assertEquals(Set.of(), outers("a"));
   }

   @Test
   void removedAndAddedSourcesAreEachWrittenOnce() throws Exception {
      AssetEntry ws = worksheetEntry();
      storeDataSource("a", ws);
      storeDataSource("b");

      handler.updateSheetDependencies(tables("b", "b"), tables("a", "a"), ws, false);

      assertDataSourceWrites(2);
      assertEquals(Set.of(), outers("a"));
      assertEquals(Set.of(ws), outers("b"));
   }

   // the data source is read again when it is written, after the other tables were processed
   @Test
   void editMadeWhileTheSheetIsProcessedSurvives() throws Exception {
      AssetEntry ws = worksheetEntry();
      AssetEntry other = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "/other", null);
      storeDataSource("a");
      AtomicInteger reads = new AtomicInteger();
      when(repository.getDataSource("a")).thenAnswer(i -> {
         XDataSource copy = (XDataSource) dataSources.get("a").clone();

         // someone else saves the data source right after the second table read it
         if(reads.incrementAndGet() == 2) {
            XDataSource edited = dataSources.get("a");
            edited.setDescription("edited");
            edited.addOuterDependency(other);
         }

         return copy;
      });

      handler.updateSheetDependencies(tables("a", "a"), null, ws, false);

      assertEquals("edited", dataSources.get("a").getDescription());
      assertEquals(Set.of(ws, other), outers("a"));
   }

   // a later table that fails doesn't lose what was collected before it
   @Test
   void changesAreWrittenWhenALaterTableFails() throws Exception {
      AssetEntry ws = worksheetEntry();
      storeDataSource("a");
      when(repository.getDataSource("broken")).thenThrow(new RemoteException("broken"));

      handler.updateSheetDependencies(tables("a", "broken"), null, ws, false);

      assertEquals(Set.of(ws), outers("a"));
   }

   @Test
   void importBatchWritesAfterTheDeferredAdditions() throws Exception {
      AssetEntry ws = worksheetEntry();
      storeDataSource("a", ws);
      DependencyStorageService service =
         DependencyStorageServiceTestAccess.create(keyValueStorageManager);

      try(DependencyStorageService.Batch batch = service.beginBatch()) {
         handler.updateSheetDependencies(tables("a", "a"), tables("a", "a"), ws, false);

         // the removal is written right away, once, and the addition is deferred
         assertDataSourceWrites(1);
         assertEquals(Set.of(), outers("a"));
      }

      assertDataSourceWrites(2);
      assertEquals(Set.of(ws), outers("a"));
   }

   private static AssetEntry worksheetEntry() {
      return new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "/ws", null);
   }

   /** A worksheet with one physical table per data source name. */
   private static Worksheet tables(String... names) {
      Worksheet ws = new Worksheet();

      for(int i = 0; i < names.length; i++) {
         BoundTableAssembly table = new BoundTableAssembly(ws, "t" + i);
         table.setSourceInfo(new SourceInfo(XSourceInfo.PHYSICAL_TABLE, names[i], "T" + i));
         ws.addAssembly(table);
      }

      return ws;
   }

   /** Stores a data source; reads return copies and writes replace it, like the registry. */
   private void storeDataSource(String name, AssetEntry... outers) throws Exception {
      XDataSource source = new TestDataSource(name);

      for(AssetEntry entry : outers) {
         source.addOuterDependency(entry);
      }

      dataSources.put(name, source);
      when(repository.getDataSource(name))
         .thenAnswer(i -> (XDataSource) dataSources.get(name).clone());
      doAnswer(i -> {
         XDataSource saved = i.getArgument(0);
         dataSources.put(saved.getName(), (XDataSource) saved.clone());
         return null;
      }).when(dataSourceRegistry).setDataSource(
         any(XDataSource.class), isNull(), eq(false), eq(false), eq(false), eq(true));
   }

   private Set<Object> outers(String name) {
      return new HashSet<>(Arrays.asList(dataSources.get(name).getOuterDependencies()));
   }

   private void assertDataSourceWrites(int count) {
      verify(dataSourceRegistry, times(count)).setDataSource(
         any(XDataSource.class), isNull(), eq(false), eq(false), eq(false), eq(true));
   }

   @Autowired
   private DataSourceRegistry dataSourceRegistry;

   @Autowired
   private KeyValueStorageManager keyValueStorageManager;

   private final Map<String, XDataSource> dataSources = new HashMap<>();
   private XRepository repository;

   private static final String HELPER_SCRIPT_NAME = "helperFunc";

   private static final class TestDataSource extends XDataSource {
      TestDataSource(String name) {
         super("test");
         setName(name);
      }

      @Override
      public inetsoft.uql.schema.UserVariable[] getParameters() {
         return new inetsoft.uql.schema.UserVariable[0];
      }
   }
}
