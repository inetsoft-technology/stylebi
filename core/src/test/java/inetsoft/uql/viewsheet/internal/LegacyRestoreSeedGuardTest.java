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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.TableDataPath;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A state or bookmark restore re-runs the chrome seed. On a legacy assembly it must not replace
 * the default tier an older asset stored (a black title or cell foreground, say), yet it must
 * still put the classic chrome back over modern chrome - the bookmark taken before a Revert.
 * Creation, Modernize and Revert are not restores and always write.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class LegacyRestoreSeedGuardTest {
   private static final String BLACK = "0";

   // assemblies are marked at creation from the gate, so a legacy assembly needs the gate off
   @BeforeEach
   void gateOff() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
   }

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
   }

   private static VSFormat titleDefault(VSAssemblyInfo info) {
      return info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getDefaultFormat();
   }

   private static VSFormat cellDefault(VSAssemblyInfo info) {
      return info.getFormatInfo().getFormat(new TableDataPath(-1, TableDataPath.DETAIL))
         .getDefaultFormat();
   }

   private static TableVSAssemblyInfo newTable() {
      TableVSAssembly table = new TableVSAssembly(new Viewsheet(), "Table1");
      table.getVSAssemblyInfo().initDefaultFormat();
      return (TableVSAssemblyInfo) table.getVSAssemblyInfo();
   }

   private static ChartVSAssemblyInfo newChart() {
      ChartVSAssembly chart = new ChartVSAssembly(new Viewsheet(), "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   private static SelectionListVSAssemblyInfo newSelectionList() {
      SelectionListVSAssembly list = new SelectionListVSAssembly(new Viewsheet(), "Selection1");
      list.getVSAssemblyInfo().initDefaultFormat();
      return (SelectionListVSAssemblyInfo) list.getVSAssemblyInfo();
   }

   @Test
   void restoreKeepsAStoredBlackTableTitle() {
      TableVSAssemblyInfo info = newTable();
      VSFormat title = titleDefault(info);
      title.setForegroundValue(BLACK);
      title.setBackgroundValue("0xeeeeee");

      info.seedChromeDefaults(VizContext.ofRestore(info));

      assertEquals(BLACK, title.getForegroundValue(),
                   "an older asset's black title text must survive a restore");
      assertEquals("0xeeeeee", title.getBackgroundValue());
   }

   @Test
   void creationStillWritesTheLegacyTableTitle() {
      TableVSAssemblyInfo info = newTable();
      VSFormat title = titleDefault(info);
      title.setForegroundValue(BLACK);
      title.setBackgroundValue("0xeeeeee");

      // not a restore: this is the path creation and Revert take
      info.seedChromeDefaults(VizContext.of(info));

      assertNull(title.getForegroundValue());
      assertEquals(VSAssemblyInfo.DEFAULT_TITLE_BG, title.getBackgroundValue());
   }

   @Test
   void restoreStillUndoesModernTableTitleChrome() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      TableVSAssemblyInfo info = newTable();
      info.setVizMark(VizMark.fromGate());
      info.seedChromeDefaults(VizContext.of(info));
      assertNotNull(titleDefault(info).getForegroundValue(), "the modern seed wrote a colour");

      // a bookmark taken before a Revert lands on a now-legacy assembly
      info.setVizMark(null);
      info.seedChromeDefaults(VizContext.ofRestore(info));

      assertNull(titleDefault(info).getForegroundValue());
      assertEquals(VSAssemblyInfo.DEFAULT_TITLE_BG, titleDefault(info).getBackgroundValue());
   }

   @Test
   void restoreKeepsAStoredBlackSelectionCell() {
      SelectionListVSAssemblyInfo info = newSelectionList();
      cellDefault(info).setForegroundValue(BLACK);

      info.seedChromeDefaults(VizContext.ofRestore(info));

      assertEquals(BLACK, cellDefault(info).getForegroundValue());
   }

   @Test
   void restoreStillUndoesTheDarkSelectionCellInk() {
      SelectionListVSAssemblyInfo info = newSelectionList();
      cellDefault(info).setForegroundValue(VSObjectChromeDefaults.darkForegroundValue());

      info.seedChromeDefaults(VizContext.ofRestore(info));

      assertEquals(VSObjectChromeDefaults.legacyCellForegroundValue(),
                   cellDefault(info).getForegroundValue());
   }

   @Test
   void creationStillWritesTheLegacySelectionCell() {
      SelectionListVSAssemblyInfo info = newSelectionList();
      cellDefault(info).setForegroundValue(BLACK);

      info.seedChromeDefaults(VizContext.of(info));

      assertEquals(VSObjectChromeDefaults.legacyCellForegroundValue(),
                   cellDefault(info).getForegroundValue());
   }

   @Test
   void restoreKeepsAStoredBlackChartTitle() {
      ChartVSAssemblyInfo info = newChart();
      VSFormat title = titleDefault(info);
      title.setForegroundValue(BLACK);

      info.seedChromeDefaults(VizContext.ofRestore(info));

      assertEquals(BLACK, title.getForegroundValue());
   }

   @Test
   void restoreKeepsAStoredObjectBorderColour() {
      TableVSAssemblyInfo info = newTable();
      VSFormat obj = info.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH).getDefaultFormat();
      java.awt.Color stored = new java.awt.Color(0x888888);
      obj.setBorderColorsValue(new BorderColors(stored, stored, stored, stored));

      info.seedChromeDefaults(VizContext.ofRestore(info));

      assertEquals(new BorderColors(stored, stored, stored, stored), obj.getBorderColorsValue());
   }

   @Test
   void keepsStoredIsFalseOutsideALegacyRestore() {
      SelectionListVSAssemblyInfo info = newSelectionList();

      assertFalse(VizContext.of(info).keepsStored(BLACK), "creation always writes");
      assertFalse(VizContext.ofTransition(info.getViewsheet(), null).keepsStored(BLACK),
                  "Revert always writes");
      assertFalse(VizContext.ofRestore(info).keepsStored(null), "nothing stored, nothing to keep");
      assertFalse(VizContext.ofRestore(info).keepsStored(BLACK, BLACK),
                  "a value a modern seed wrote is replaceable");
      assertTrue(VizContext.ofRestore(info).keepsStored(BLACK, "0x2b2b2b"));
   }
}
