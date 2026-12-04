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
 * Bug #82587: a list input (ComboBox, CheckBox, RadioButton) of a large column was sent twice
 * after a selection, as a RefreshVSObjectCommand that was flushed alone while executeView ran,
 * and then as an AddVSObjectCommand. When an Add of the same list input follows in the same
 * pass, the Refresh must not be built or sent; everything else must stay as it was.
 * <p>
 * The service is a real one with the two frame builders recorded: "R:name" is a Refresh
 * (refreshVSObject), "A:name" an Add (addDeleteVSObject).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CoreLifecycleServiceListInputRefreshTest {
   List<String> frames;
   CoreLifecycleService service;
   RuntimeViewsheet rvs;
   Viewsheet vs;
   ViewsheetSandbox box;
   CommandDispatcher dispatcher;
   MockedStatic<VSEventUtil> eventUtil;
   boolean visible = true;

   @BeforeEach
   void setUp() throws Exception {
      frames = new ArrayList<>();
      service = mock(CoreLifecycleService.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));
      doAnswer(inv -> {
         frames.add("R:" + ((VSAssembly) inv.getArgument(0)).getAbsoluteName());
         return null;
      }).when(service).refreshVSObject(any(), any(), any(), any(), any());
      doAnswer(inv -> {
         frames.add("A:" + ((VSAssembly) inv.getArgument(1)).getAbsoluteName());
         return null;
      }).when(service).addDeleteVSObject(any(), any(), any());
      doNothing().when(service).setPermission(any(), any(), any());

      vs = mock(Viewsheet.class);
      box = mock(ViewsheetSandbox.class);
      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssemblies(true)).thenReturn(new Assembly[0]);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      dispatcher = mock(CommandDispatcher.class);
      when(dispatcher.detach()).thenReturn(dispatcher);

      eventUtil = mockStatic(VSEventUtil.class);
      eventUtil.when(() -> VSEventUtil.isVisible(any(RuntimeViewsheet.class),
                                                 any(VSAssembly.class)))
         .thenAnswer(inv -> visible);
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
      return assembly;
   }

   private static AssemblyEntry entry(String name) {
      return new AssemblyEntry(name, Viewsheet.TABLE_VIEW_ASSET);
   }

   private void run(String selected, boolean included, List<String> dataList,
                    List<String> viewList)
      throws Exception
   {
      ChangedAssemblyList clist = new ChangedAssemblyList();
      dataList.forEach(n -> clist.getDataList().add(entry(n)));
      viewList.forEach(n -> clist.getViewList().add(entry(n)));
      service.execute(rvs, selected, "", clist, dispatcher, included, true, null);
   }

   /** The list is in the data list only: its Add is sent right after, so no Refresh. */
   @Test
   void dataListOnlyListInputGetsOnlyAdd() throws Exception {
      assembly(ComboBoxVSAssembly.class, "ComboBox1");
      run("Other", true, List.of("ComboBox1"), List.of());
      assertEquals(List.of("A:ComboBox1"), frames);
   }

   /** The list is in the data and view lists: the Add is sent after executeView. */
   @Test
   void dataAndViewListListInputGetsOnlyAdd() throws Exception {
      assembly(ComboBoxVSAssembly.class, "ComboBox1");
      run("Other", true, List.of("ComboBox1"), List.of("ComboBox1"));
      assertEquals(List.of("A:ComboBox1"), frames);
   }

   @Test
   void checkBoxAndRadioButtonGetOnlyAdd() throws Exception {
      assembly(CheckBoxVSAssembly.class, "CheckBox1");
      assembly(RadioButtonVSAssembly.class, "Radio1");
      run("Other", true, List.of("CheckBox1", "Radio1"), List.of("CheckBox1", "Radio1"));
      assertEquals(List.of("A:CheckBox1", "A:Radio1"), frames);
   }

   /**
    * The assembly that was selected itself and is not included gets no Add (the client
    * already has the new selection), so its Refresh is the only update and must stay.
    */
   @Test
   void selectedAssemblyNotIncludedKeepsRefresh() throws Exception {
      assembly(ComboBoxVSAssembly.class, "ComboBox1");
      run("ComboBox1", false, List.of("ComboBox1"), List.of());
      assertEquals(List.of("R:ComboBox1"), frames);

      frames.clear();
      run("ComboBox1", false, List.of("ComboBox1"), List.of("ComboBox1"));
      assertEquals(List.of("R:ComboBox1"), frames);
   }

   /** The selected assembly, when included, is added like any other. */
   @Test
   void selectedAssemblyIncludedGetsOnlyAdd() throws Exception {
      assembly(ComboBoxVSAssembly.class, "ComboBox1");
      run("ComboBox1", true, List.of("ComboBox1"), List.of("ComboBox1"));
      assertEquals(List.of("A:ComboBox1"), frames);
   }

   /** Other assembly types (not a list input) keep Refresh then Add. */
   @Test
   void otherAssemblyTypesKeepRefreshAndAdd() throws Exception {
      assembly(SelectionListVSAssembly.class, "SelList1");
      run("Other", true, List.of("SelList1"), List.of());
      assertEquals(List.of("R:SelList1", "A:SelList1"), frames);
   }

   /** In embed-assembly mode addDeleteVSObject may send nothing, so the Refresh stays. */
   @Test
   void embedAssemblyModeKeepsRefresh() throws Exception {
      assembly(ComboBoxVSAssembly.class, "ComboBox1");
      when(rvs.getEmbedAssemblyInfo()).thenReturn(mock(EmbedAssemblyInfo.class));
      run("Other", true, List.of("ComboBox1"), List.of());
      assertEquals(List.of("R:ComboBox1", "A:ComboBox1"), frames);
   }

   /** The second occurrence of an assembly in the data list gets no Add, so it keeps its Refresh. */
   @Test
   void duplicateDataEntryKeepsItsRefresh() throws Exception {
      assembly(ComboBoxVSAssembly.class, "ComboBox1");
      run("Other", true, List.of("ComboBox1", "ComboBox1"), List.of());
      assertEquals(List.of("A:ComboBox1", "R:ComboBox1"), frames);
   }

   /** An invisible list input is not refreshed (and is removed by the Add), as before. */
   @Test
   void invisibleListInputIsNotRefreshed() throws Exception {
      assembly(ComboBoxVSAssembly.class, "ComboBox1");
      visible = false;
      run("Other", true, List.of("ComboBox1"), List.of());
      assertEquals(List.of("A:ComboBox1"), frames);
   }

   /** The side effects of refreshVSAssembly stay when only the Refresh is skipped. */
   @Test
   void skippingTheRefreshKeepsTheAssemblyInfoUpdate() throws Exception {
      ComboBoxVSAssembly combo = assembly(ComboBoxVSAssembly.class, "ComboBox1");
      service.refreshVSAssembly(rvs, combo, dispatcher, false);
      verify(combo).setVSAssemblyInfo(any());
      assertEquals(List.of(), frames);

      service.refreshVSAssembly(rvs, combo, dispatcher, true);
      assertEquals(List.of("R:ComboBox1"), frames);

      frames.clear();
      service.refreshVSAssembly(rvs, combo, dispatcher);
      assertEquals(List.of("R:ComboBox1"), frames);
   }

   /** A list input embedded in a viewsheet still refreshes its parent viewsheet. */
   @Test
   void skippingTheRefreshKeepsTheEmbeddedParentRefresh() throws Exception {
      ComboBoxVSAssembly combo = assembly(ComboBoxVSAssembly.class, "ComboBox1");
      Viewsheet parent = assembly(Viewsheet.class, "Viewsheet1");
      when(combo.isEmbedded()).thenReturn(true);
      when(combo.getViewsheet()).thenReturn(parent);

      service.refreshVSAssembly(rvs, combo, dispatcher, false);
      assertEquals(List.of("R:Viewsheet1"), frames);
   }

   /** The ready listener sends the Add right after, so a list input gets only the Add. */
   @Test
   void readyListenerListInputGetsOnlyAdd() throws Exception {
      assembly(ComboBoxVSAssembly.class, "ComboBox1");
      assembly(SelectionListVSAssembly.class, "SelList1");
      ChangedAssemblyList clist = service.createList(true, dispatcher, rvs, "");

      clist.addReady(entry("ComboBox1"), true);
      clist.addReady(entry("SelList1"), true);
      assertEquals(List.of("A:ComboBox1", "R:SelList1", "A:SelList1"), frames);
   }
}
