/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
package inetsoft.report.composition;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.XMLSerializable;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82546: the runtime item list of a combobox (values, labels, formats) holds every value of
 * the bound column and was serialized into every runtime sheet state snapshot and undo/redo
 * checkpoint, which ran the server out of memory for a column of a million distinct values.
 * The snapshot omits the list, the restore constructor refills it, and checkpoints drop it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                       initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = { "EmbeddedVS1.zip" })
@Tag("slow")
@Tag("integration")
public class ListInputStateTest {
   private static final int SIZE = 20000;
   private static final String MARK = "RUNTIME_ONLY_";
   private static final String NAME = "ComboBox82546";

   @Test
   void stateOmitsRuntimeListAndRestoreRefillsIt() throws Exception {
      RuntimeViewsheet rvs1 = vs1Resource.getRuntimeViewsheet();
      ComboBoxVSAssemblyInfo info = addCombo(rvs1);
      fillBigRuntimeList(info);
      info.setSelectedObject("b");

      ObjectMapper mapper = RuntimeSheetCache.createObjectMapper();
      RuntimeViewsheetState state = rvs1.saveState(mapper);

      assertNotNull(state.getOriginalVs());
      assertFalse(state.getOriginalVs().contains(MARK),
                  "the runtime list must not be part of the state");
      assertTrue(state.getOriginalVs().length() < 200_000,
                 "the state must not grow with the list, was " + state.getOriginalVs().length());

      // the live sheet is unchanged by saving the state
      assertEquals(SIZE, info.getValues().length);
      assertEquals(SIZE, info.getLabels().length);

      RuntimeViewsheet rvs2 = new RuntimeViewsheet(state, mapper);
      // RuntimeSheetCache refills outside its lock right after restoring
      rvs2.refillListInputs();
      ComboBoxVSAssemblyInfo info2 = (ComboBoxVSAssemblyInfo)
         rvs2.getViewsheet().getAssembly(NAME).getVSAssemblyInfo();

      // refilled from the data source: the three embedded values, the selection is kept
      assertArrayEquals(new Object[] { "a", "b", "c" }, info2.getValues());
      assertEquals(3, info2.getLabels().length);
      assertEquals("b", info2.getSelectedObject());
   }

   @Test
   void checkpointDropsRuntimeListButLiveSheetKeepsIt() throws Exception {
      RuntimeViewsheet rvs = vs1Resource.getRuntimeViewsheet();
      ComboBoxVSAssemblyInfo info = addCombo(rvs);
      fillBigRuntimeList(info);
      info.setSelectedObject("b");
      Object[] liveValues = info.getValues();

      Viewsheet point = rvs.getViewsheet().prepareCheckpoint();
      ComboBoxVSAssemblyInfo pinfo = (ComboBoxVSAssemblyInfo)
         point.getAssembly(NAME).getVSAssemblyInfo();

      assertEquals(0, pinfo.getValues().length);
      assertEquals(0, pinfo.getLabels().length);
      assertEquals(0, pinfo.getFormats().length);
      assertNull(pinfo.getRListData());
      assertEquals("b", pinfo.getSelectedObject());

      // the shared arrays of the live sheet are not touched
      assertSame(liveValues, info.getValues());
      assertEquals(SIZE, info.getValues().length);
      assertEquals(SIZE, info.getLabels().length);
      assertNotNull(info.getRListData());
   }

   @Test
   void undoRedoKeepsSelectionAndRefillsList() throws Exception {
      RuntimeViewsheet rvs = vs1Resource.getRuntimeViewsheet();
      ComboBoxVSAssemblyInfo info = addCombo(rvs);
      info.setSelectedObject("c");
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
      box.executeView(NAME, true);
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
      info.setSelectedObject("a");
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      ComboBoxVSAssemblyInfo undone = (ComboBoxVSAssemblyInfo)
         rvs.getViewsheet().getAssembly(NAME).getVSAssemblyInfo();
      assertEquals("c", undone.getSelectedObject());
      // the checkpoint holds no list, only the refresh that follows undo rebuilds it
      assertEquals(0, undone.getValues().length);

      // the refresh that follows undo rebuilds the list
      rvs.getViewsheetSandbox().orElseThrow().reset(
         null, rvs.getViewsheet().getAssemblies(), new ChangedAssemblyList(), true, true, null);
      assertArrayEquals(new Object[] { "a", "b", "c" }, undone.getValues());
      assertEquals("c", undone.getSelectedObject());

      assertTrue(rvs.redo(new ChangedAssemblyList()));
      ComboBoxVSAssemblyInfo redone = (ComboBoxVSAssemblyInfo)
         rvs.getViewsheet().getAssembly(NAME).getVSAssemblyInfo();
      assertEquals("a", redone.getSelectedObject());
   }

   @Test
   void rollbackRefillsList() throws Exception {
      RuntimeViewsheet rvs = vs1Resource.getRuntimeViewsheet();
      ComboBoxVSAssemblyInfo info = addCombo(rvs);
      info.setSelectedObject("c");
      rvs.getViewsheetSandbox().orElseThrow().executeView(NAME, true);
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
      info.setSelectedObject("a");

      rvs.rollback();
      ComboBoxVSAssemblyInfo rolled = (ComboBoxVSAssemblyInfo)
         rvs.getViewsheet().getAssembly(NAME).getVSAssemblyInfo();
      assertArrayEquals(new Object[] { "a", "b", "c" }, rolled.getValues());
      assertEquals("c", rolled.getSelectedObject());
   }

   /**
    * Bug #84670: a refused write restores the current checkpoint, which holds no runtime item
    * list, so every list input of the sheet (not only the refused one) read back without values
    * and labels until something refreshed the sheet.
    */
   @Test
   void restoreCurrentCheckpointRefillsAllListInputs() throws Exception {
      RuntimeViewsheet rvs = vs1Resource.getRuntimeViewsheet();
      Viewsheet vs = rvs.getViewsheet();
      ComboBoxVSAssemblyInfo comboInfo = addCombo(rvs);
      comboInfo.setSelectedObject("c");

      RadioButtonVSAssembly radio = new RadioButtonVSAssembly(vs, "Radio84670");
      radio.setListData(abcData());
      radio.setSourceType(ListInputVSAssembly.EMBEDDED_SOURCE);
      vs.addAssembly(radio);
      CheckBoxVSAssembly check = new CheckBoxVSAssembly(vs, "Check84670");
      check.setListData(abcData());
      check.setSourceType(ListInputVSAssembly.EMBEDDED_SOURCE);
      vs.addAssembly(check);

      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
      box.executeView(NAME, true);
      box.executeView("Radio84670", true);
      box.executeView("Check84670", true);
      rvs.addCheckpoint(vs.prepareCheckpoint());

      assertTrue(rvs.restoreCurrentCheckpoint());

      Viewsheet restored = rvs.getViewsheet();

      for(String name : new String[] { NAME, "Radio84670", "Check84670" }) {
         ListInputVSAssemblyInfo info = (ListInputVSAssemblyInfo)
            restored.getAssembly(name).getVSAssemblyInfo();
         assertArrayEquals(new Object[] { "a", "b", "c" }, info.getValues(), name);
         assertEquals(3, info.getLabels().length, name);
      }

      ComboBoxVSAssemblyInfo restoredCombo = (ComboBoxVSAssemblyInfo)
         restored.getAssembly(NAME).getVSAssemblyInfo();
      assertEquals("c", restoredCombo.getSelectedObject());
   }

   private static ListData abcData() {
      ListData data = new ListData();
      data.setValues(new Object[] { "a", "b", "c" });
      data.setLabels(new String[] { "a", "b", "c" });
      return data;
   }

   @Test
   void formInputKeepsRuntimeListDataInCheckpoint() throws Exception {
      RuntimeViewsheet rvs = vs1Resource.getRuntimeViewsheet();
      ComboBoxVSAssemblyInfo info = addCombo(rvs);
      info.setForm(true);
      fillBigRuntimeList(info);

      Viewsheet point = rvs.getViewsheet().prepareCheckpoint();
      ComboBoxVSAssemblyInfo pinfo = (ComboBoxVSAssemblyInfo)
         point.getAssembly(NAME).getVSAssemblyInfo();

      assertEquals(0, pinfo.getValues().length);
      assertNotNull(pinfo.getRListData());
   }

   @Test
   void nestedViewsheetListIsStrippedFromCheckpoint() throws Exception {
      RuntimeViewsheet rvs = vs1Resource.getRuntimeViewsheet();
      Viewsheet vs = rvs.getViewsheet();
      Viewsheet child = new Viewsheet();
      child.getVSAssemblyInfo().setName("Embedded82546");
      child.setEntry(vs.getEntry());
      ComboBoxVSAssembly combo = new ComboBoxVSAssembly(child, NAME);
      child.addAssembly(combo);
      vs.addAssembly(child);
      fillBigRuntimeList((ComboBoxVSAssemblyInfo) combo.getVSAssemblyInfo());

      Viewsheet point = vs.prepareCheckpoint();
      int found = 0;

      for(Assembly assembly : point.getAssemblies(true)) {
         if(assembly.getInfo() instanceof ListInputVSAssemblyInfo) {
            found++;
            assertEquals(0, ((ListInputVSAssemblyInfo) assembly.getInfo()).getValues().length);
         }
      }

      assertEquals(1, found);

   }

   @Test
   void flagIsResetWhenTheActionThrows() throws Exception {
      RuntimeViewsheet rvs = vs1Resource.getRuntimeViewsheet();
      fillBigRuntimeList(addCombo(rvs));

      assertThrows(IllegalStateException.class, () -> ListInputVSAssemblyInfo.skipRuntimeList(
         () -> { throw new IllegalStateException("test"); }));
      assertTrue(xml(rvs.getViewsheet().getAssembly(NAME)).contains(MARK));
   }

   private static String xml(XMLSerializable obj) {
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      obj.writeXML(writer);
      writer.flush();
      return buffer.toString();
   }

   @Test
   void assetWriteXmlStillContainsRuntimeList() throws Exception {
      RuntimeViewsheet rvs = vs1Resource.getRuntimeViewsheet();
      ComboBoxVSAssemblyInfo info = addCombo(rvs);
      fillBigRuntimeList(info);

      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      rvs.getViewsheet().getAssembly(NAME).writeXML(writer);
      writer.flush();
      String xml = buffer.toString();

      assertTrue(xml.contains("<values>"));
      assertTrue(xml.contains(MARK + (SIZE - 1)));
   }

   private static ComboBoxVSAssemblyInfo addCombo(RuntimeViewsheet rvs) {
      Viewsheet vs = rvs.getViewsheet();
      ComboBoxVSAssembly combo = new ComboBoxVSAssembly(vs, NAME);
      ListData data = new ListData();
      data.setValues(new Object[] { "a", "b", "c" });
      data.setLabels(new String[] { "a", "b", "c" });
      combo.setListData(data);
      combo.setSourceType(ListInputVSAssembly.EMBEDDED_SOURCE);
      vs.addAssembly(combo);
      return (ComboBoxVSAssemblyInfo) combo.getVSAssemblyInfo();
   }

   private static void fillBigRuntimeList(ComboBoxVSAssemblyInfo info) {
      Object[] values = new Object[SIZE];
      String[] labels = new String[SIZE];

      for(int i = 0; i < SIZE; i++) {
         values[i] = MARK + i;
         labels[i] = MARK + i;
      }

      info.setValues(values);
      info.setLabels(labels);
      ListData rdata = new ListData();
      rdata.setValues(values);
      rdata.setLabels(labels);
      info.setRListData(rdata);
   }

   private static OpenViewsheetEvent createOpenViewsheetEvent(String assetId) {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(assetId);
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   @Order(1)
   RuntimeViewsheetExtension vs1Resource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent(VS1_ASSET_ID));

   private static final String VS1_ASSET_ID = "1^128^__NULL__^EmbeddedVS1^host-org";
}
