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
package inetsoft.uql.viewsheet.internal;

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

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Feature #85352: the host page's theme moves only assemblies that already carry a mark (D22,
 * rows 10, 11, 12, D28), and a copy of the sheet is a private runtime copy (row 9).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VizModernizeMarkedOnlyTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
   }

   private static TableVSAssemblyInfo add(Viewsheet vs, String name) {
      TableVSAssembly assembly = new TableVSAssembly(vs, name);
      assembly.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(assembly);
      return (TableVSAssemblyInfo) assembly.getVSAssemblyInfo();
   }

   private static String xml(Viewsheet vs) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      vs.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   /** Light-marked, dark-marked and classic table, the sheet itself unmarked. */
   private Viewsheet partlyMarked() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Viewsheet vs = new Viewsheet();
      add(vs, "Light");
      add(vs, "Dark");
      add(vs, "Classic");
      ((VSAssembly) vs.getAssembly("Light")).getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      ((VSAssembly) vs.getAssembly("Dark")).getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);
      return vs;
   }

   private static VizMark markOf(Viewsheet vs, String name) {
      return ((VSAssembly) vs.getAssembly(name)).getVSAssemblyInfo().getVizMark();
   }

   @Test
   void markForThemeAcceptsLightAndDarkIgnoringCase() {
      assertEquals(VizMark.MODERN_DARK, VizModernizeUtil.markForTheme("dark"));
      assertEquals(VizMark.MODERN_DARK, VizModernizeUtil.markForTheme("Dark"));
      assertEquals(VizMark.MODERN_LIGHT, VizModernizeUtil.markForTheme("LIGHT"));
      assertNull(VizModernizeUtil.markForTheme("auto"));
      assertNull(VizModernizeUtil.markForTheme("blue"));
      assertNull(VizModernizeUtil.markForTheme(""));
      assertNull(VizModernizeUtil.markForTheme(null));
   }

   @Test
   void partlyMarkedSheetChangesOnlyTheMarkedAssemblies() {
      Viewsheet vs = partlyMarked();

      VizModernizeUtil.applyMarkToMarked(vs, VizMark.MODERN_DARK);

      assertEquals(VizMark.MODERN_DARK, markOf(vs, "Light"));
      assertEquals(VizMark.MODERN_DARK, markOf(vs, "Dark"));
      assertNull(markOf(vs, "Classic"), "a classic assembly is never modernized by the host");
   }

   @Test
   void theSameMarkIsNotRewritten() {
      Viewsheet vs = partlyMarked();
      assertEquals(1, VizModernizeUtil.applyMarkToMarked(vs, VizMark.MODERN_LIGHT),
                   "only the dark one moves");
      assertEquals(0, VizModernizeUtil.applyMarkToMarked(vs, VizMark.MODERN_LIGHT), "idempotent");
   }

   @Test
   void aFullyClassicSheetIsIdenticalBeforeAndAfter() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Viewsheet vs = new Viewsheet();
      add(vs, "A");
      add(vs, "B");
      String before = xml(vs);

      assertEquals(0, VizModernizeUtil.applyMarkToMarked(vs, VizMark.MODERN_DARK));
      assertEquals(0, VizModernizeUtil.applyMarkToMarked(vs, VizMark.MODERN_LIGHT));

      assertEquals(before, xml(vs));
      assertFalse(VizModernizeUtil.hasMarked(vs), "the sheet stays classic, so the client warns");
   }

   @Test
   void noMarkStampsNothing() {
      Viewsheet vs = partlyMarked();
      String before = xml(vs);
      assertEquals(0, VizModernizeUtil.applyMarkToMarked(vs, null));
      assertEquals(before, xml(vs));
   }

   @Test
   void anAuthorSetValueSurvivesTheStamp() {
      Viewsheet vs = partlyMarked();
      TableVSAssemblyInfo table = (TableVSAssemblyInfo) ((VSAssembly) vs.getAssembly("Light"))
         .getVSAssemblyInfo();
      table.getFormat().getUserDefinedFormat().setForegroundValue("0xff0000");

      VizModernizeUtil.applyMarkToMarked(vs, VizMark.MODERN_DARK);

      assertEquals("0xff0000", table.getFormat().getUserDefinedFormat().getForegroundValue());
   }

   @Test
   void theHostValueWinsOverAnEarlierStamp() {
      Viewsheet vs = partlyMarked();
      // a Follow-style stamp first, then the host's, last
      VizModernizeUtil.applyMarkToMarked(vs, VizMark.MODERN_DARK);
      VizModernizeUtil.applyMarkToMarked(vs, VizMark.MODERN_LIGHT);
      assertEquals(VizMark.MODERN_LIGHT, markOf(vs, "Light"));
      assertEquals(VizMark.MODERN_LIGHT, markOf(vs, "Dark"));
   }

   @Test
   void aStampedCopyLeavesTheSourceSheetUntouched() {
      // row 9: the runtime holds a clone; stamping it must not reach the stored/cached sheet
      Viewsheet stored = partlyMarked();
      String storedBefore = xml(stored);

      Viewsheet runtimeDark = stored.clone();
      Viewsheet runtimeLight = stored.clone();
      VizModernizeUtil.applyMarkToMarked(runtimeDark, VizMark.MODERN_DARK);
      VizModernizeUtil.applyMarkToMarked(runtimeLight, VizMark.MODERN_LIGHT);

      assertEquals(VizMark.MODERN_DARK, markOf(runtimeDark, "Light"));
      assertEquals(VizMark.MODERN_LIGHT, markOf(runtimeLight, "Dark"));
      assertEquals(VizMark.MODERN_LIGHT, markOf(stored, "Light"));
      assertEquals(VizMark.MODERN_DARK, markOf(stored, "Dark"));
      assertEquals(storedBefore, xml(stored));
   }

   @Test
   void aSheetMarkedOnlyOnItselfCountsAsMarked() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Viewsheet vs = new Viewsheet();
      add(vs, "A");
      vs.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);

      assertTrue(VizModernizeUtil.hasMarked(vs));
      VizModernizeUtil.applyMarkToMarked(vs, VizMark.MODERN_DARK);
      assertEquals(VizMark.MODERN_DARK, vs.getVSAssemblyInfo().getVizMark());
      assertNull(markOf(vs, "A"));
   }
}
