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
package inetsoft.web.viewsheet.service;

import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.AssemblyEntry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.web.embed.EmbedAssemblyInfo;
import inetsoft.web.viewsheet.command.ChartReloadingCommand;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Charts that a change re-sends are told to drop their old pictures first, but only when the
 * page has enough charts for that to matter (a page with many charts lays out every old and new
 * picture for each chart that swaps). The frames are "C:name" for a ChartReloadingCommand and
 * "A:name" for the Add that follows it, so the order shows that every chart is told before the
 * first new one arrives.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CoreLifecycleServiceChartReloadTest {
   List<String> frames;
   CoreLifecycleService service;
   RuntimeViewsheet rvs;
   Viewsheet vs;
   ViewsheetSandbox box;
   CommandDispatcher dispatcher;
   MockedStatic<VSEventUtil> eventUtil;
   List<Assembly> all;

   @BeforeEach
   void setUp() throws Exception {
      frames = new ArrayList<>();
      all = new ArrayList<>();
      service = mock(CoreLifecycleService.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));
      doAnswer(inv -> {
         frames.add("A:" + ((VSAssembly) inv.getArgument(1)).getAbsoluteName());
         return null;
      }).when(service).addDeleteVSObject(any(), any(), any());
      doNothing().when(service).refreshVSObject(any(), any(), any(), any(), any());
      doNothing().when(service).setPermission(any(), any(), any());

      vs = mock(Viewsheet.class);
      box = mock(ViewsheetSandbox.class);
      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssemblies(true)).thenAnswer(inv -> all.toArray(new Assembly[0]));
      when(vs.getAssemblies(false)).thenAnswer(inv -> all.toArray(new Assembly[0]));
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      dispatcher = mock(CommandDispatcher.class);
      when(dispatcher.detach()).thenReturn(dispatcher);
      doAnswer(inv -> {
         frames.add("C:" + inv.getArgument(0));
         return null;
      }).when(dispatcher).sendCommand(anyString(), any(ChartReloadingCommand.class));

      eventUtil = mockStatic(VSEventUtil.class);
      eventUtil.when(() -> VSEventUtil.isVisible(any(RuntimeViewsheet.class),
                                                 any(VSAssembly.class)))
         .thenReturn(true);
      eventUtil.when(() -> VSEventUtil.getAssemblyInfo(any(RuntimeViewsheet.class),
                                                       any(VSAssembly.class)))
         .thenAnswer(inv -> mock(VSAssemblyInfo.class));
   }

   @AfterEach
   void tearDown() {
      eventUtil.close();
   }

   private <T extends VSAssembly> T assembly(Class<T> type, String name) {
      T assembly = mock(type);
      when(assembly.getAbsoluteName()).thenReturn(name);
      when(assembly.getName()).thenReturn(name);
      when(vs.getAssembly(name)).thenReturn(assembly);
      all.add(assembly);
      return assembly;
   }

   /** Chart1 ... ChartN on the page. */
   private List<String> charts(int n) {
      List<String> names = new ArrayList<>();

      for(int i = 1; i <= n; i++) {
         names.add("Chart" + i);
         assembly(ChartVSAssembly.class, "Chart" + i);
      }

      return names;
   }

   private static AssemblyEntry entry(String name) {
      return new AssemblyEntry(name, Viewsheet.TABLE_VIEW_ASSET);
   }

   private void run(String selected, boolean included, boolean refreshData, List<String> dataList,
                    List<String> viewList)
      throws Exception
   {
      ChangedAssemblyList clist = new ChangedAssemblyList();
      dataList.forEach(n -> clist.getDataList().add(entry(n)));
      viewList.forEach(n -> clist.getViewList().add(entry(n)));
      service.execute(rvs, selected, "", clist, dispatcher, included, refreshData, null);
   }

   private List<String> told() {
      return frames.stream().filter(f -> f.startsWith("C:")).toList();
   }

   @Test
   void costRuleNeedsTwoChartsAndEnoughWork() {
      // measured: 4 charts of 4 (16) is cheap, 8 of 8 (64) is not
      assertFalse(CoreLifecycleService.isChartReloadCostly(4, 4));
      assertTrue(CoreLifecycleService.isChartReloadCostly(8, 8));
      assertTrue(CoreLifecycleService.isChartReloadCostly(2, 20));
      assertTrue(CoreLifecycleService.isChartReloadCostly(2, 28));
      assertFalse(CoreLifecycleService.isChartReloadCostly(2, 19));
      // one chart swaps once, which is one cheap layout, however big the page is
      assertFalse(CoreLifecycleService.isChartReloadCostly(1, 100));
      assertFalse(CoreLifecycleService.isChartReloadCostly(0, 100));
   }

   /** Every chart is told, and before the first new picture is sent. */
   @Test
   void manyChartsAreToldBeforeTheFirstAdd() throws Exception {
      List<String> names = charts(8);
      run("Other", true, true, names, List.of());

      assertEquals(16, frames.size());
      assertEquals(names.stream().map(n -> "C:" + n).toList(), frames.subList(0, 8));
      assertEquals(names.stream().map(n -> "A:" + n).toList(), frames.subList(8, 16));
   }

   @Test
   void aSmallUpdateKeepsTheOldPictures() throws Exception {
      run("Other", true, true, charts(3), List.of());
      assertEquals(List.of("A:Chart1", "A:Chart2", "A:Chart3"), frames);
   }

   /** Two charts of a big page still cost two layouts of the whole page. */
   @Test
   void fewChartsOnABigPageAreToldAndTheRestAreNot() throws Exception {
      charts(28);
      run("Other", true, true, List.of("Chart3", "Chart9"), List.of());
      assertEquals(List.of("C:Chart3", "C:Chart9", "A:Chart3", "A:Chart9"), frames);
   }

   @Test
   void oneChartOnABigPageKeepsItsPicture() throws Exception {
      charts(28);
      run("Other", true, true, List.of("Chart3"), List.of());
      assertEquals(List.of("A:Chart3"), frames);
   }

   /** A chart in both lists is told once. */
   @Test
   void aChartInBothListsIsToldOnce() throws Exception {
      List<String> names = charts(8);
      run("Other", true, true, names, names);
      assertEquals(8, told().size());
   }

   /** Only charts are told; other assemblies in the lists are sent as before. */
   @Test
   void otherAssembliesAreNotTold() throws Exception {
      List<String> names = charts(8);
      assembly(SelectionListVSAssembly.class, "SelList1");
      List<String> data = new ArrayList<>(names);
      data.add("SelList1");
      run("Other", true, true, data, List.of());

      assertEquals(names.stream().map(n -> "C:" + n).toList(), told());
      assertTrue(frames.contains("A:SelList1"));
      assertFalse(frames.contains("C:SelList1"));
   }

   /**
    * The assembly that was changed itself and is not included gets no Add (the client already
    * has the new state), so it would never receive a new model and must not be told.
    */
   @Test
   void theChangedChartIsNotToldWhenItIsNotIncluded() throws Exception {
      List<String> names = charts(8);
      run("Chart1", false, true, names, List.of());

      assertFalse(frames.contains("C:Chart1"));
      assertFalse(frames.contains("A:Chart1"));
      assertEquals(7, told().size());
   }

   @Test
   void theChangedChartIsToldWhenItIsIncluded() throws Exception {
      List<String> names = charts(8);
      run("Chart1", true, true, names, List.of());
      assertTrue(frames.contains("C:Chart1"));
      assertTrue(frames.contains("A:Chart1"));
   }

   /** Without a data refresh no new models are sent, so nothing may be cleared. */
   @Test
   void nothingIsToldWithoutADataRefresh() throws Exception {
      run("Other", true, false, charts(8), List.of());
      assertEquals(List.of(), told());
   }

   /** An embedded chart (embed API) is opened by its own flow. */
   @Test
   void nothingIsToldInEmbedAssemblyMode() throws Exception {
      when(rvs.getEmbedAssemblyInfo()).thenReturn(mock(EmbedAssemblyInfo.class));
      run("Other", true, true, charts(8), List.of());
      assertEquals(List.of(), told());
   }

   @Test
   void entriesAlreadyProcessedAreNotTold() throws Exception {
      List<String> names = charts(8);
      ChangedAssemblyList clist = new ChangedAssemblyList();
      names.forEach(n -> clist.getDataList().add(entry(n)));
      clist.getProcessedList().add(entry("Chart1"));
      Set<String> reloading = CoreLifecycleService.getReloadingCharts(
         vs, "Other", clist, true, null);

      assertEquals(7, reloading.size());
      assertFalse(reloading.contains("Chart1"));
   }

   @Test
   void removedChartsAreNotTold() throws Exception {
      List<String> names = charts(8);
      ChangedAssemblyList clist = new ChangedAssemblyList();
      names.forEach(n -> clist.getDataList().add(entry(n)));
      Set<String> reloading = CoreLifecycleService.getReloadingCharts(
         vs, "Other", clist, true, List.of("Chart2"));

      assertEquals(7, reloading.size());
      assertFalse(reloading.contains("Chart2"));
   }

   /** A refresh of the whole viewsheet sends every chart, so every chart is told first. */
   @Test
   void aWholeViewsheetRefreshTellsEveryChart() {
      List<String> names = charts(8);
      assembly(SelectionListVSAssembly.class, "SelList1");
      service.sendChartReloading(rvs, dispatcher);

      assertEquals(names.stream().map(n -> "C:" + n).toList(), frames);
   }

   @Test
   void aWholeViewsheetRefreshOfASmallPageTellsNoChart() {
      charts(3);
      service.sendChartReloading(rvs, dispatcher);

      assertEquals(List.of(), frames);
   }

   @Test
   void aWholeViewsheetRefreshInEmbedAssemblyModeTellsNoChart() {
      when(rvs.getEmbedAssemblyInfo()).thenReturn(mock(EmbedAssemblyInfo.class));
      charts(8);
      service.sendChartReloading(rvs, dispatcher);

      assertEquals(List.of(), frames);
   }
}
