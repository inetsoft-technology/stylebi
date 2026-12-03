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
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VizContextTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void legacyIsOffOnEveryAxis() {
      assertFalse(VizContext.LEGACY.modern);
      assertFalse(VizContext.LEGACY.dark);
      assertEquals("dense", VizContext.LEGACY.density);
   }

   @Test
   void ofGateMatchesTheMasterGate() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      assertFalse(VizContext.ofGate().modern);

      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      assertTrue(VizContext.ofGate().modern);
   }

   @Test
   void ofGateAgreesWithTheStaticsItReplaces() {
      // the whole safety argument of this phase: ofGate() must equal today's predicates
      for(String modern : new String[]{ "true", "false" }) {
         for(String dark : new String[]{ "true", "false" }) {
            SreeEnv.setProperty("viewsheet.modernVisualization", modern);
            SreeEnv.setProperty("viewsheet.darkMode", dark);
            VizContext ctx = VizContext.ofGate();
            assertEquals(VSDensityDefaults.isModern(), ctx.modern,
                         "modern must match VSDensityDefaults.isModern()");
            assertEquals(VSDensityDefaults.isDark(), ctx.dark,
                         "dark must match VSDensityDefaults.isDark()");
            assertEquals(VSDensityDefaults.mode(), ctx.density,
                         "density must match VSDensityDefaults.mode()");
         }
      }
   }

   @Test
   void darkRequiresModern() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertFalse(VizContext.ofGate().dark, "dark is a modifier of modern, never standalone");
   }

   @Test
   void densityFallsBackToTheShippedDefault() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.density", null);
      assertEquals("compact", VizContext.ofGate().density);

      SreeEnv.setProperty("viewsheet.density", "comfortable");
      assertEquals("comfortable", VizContext.ofGate().density);
   }

   @Test
   void ofAMarkIsLegacyWhenTheGateIsOff() {
      // the org switch has the highest priority: a mark renders classic while it is off (#83075)
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      assertFalse(VizContext.of(VizMark.MODERN_LIGHT).modern);
      assertFalse(VizContext.of(VizMark.MODERN_DARK).dark, "dark never stands without modern");
   }

   @Test
   void ofMarkIgnoresTheGate() {
      // the writers of persisted values resolve the mark alone, so the stored values never depend
      // on the switch's state at that moment
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      assertTrue(VizContext.ofMark(VizMark.MODERN_LIGHT).modern);
      assertTrue(VizContext.ofMark(VizMark.MODERN_DARK).dark);
      assertFalse(VizContext.ofMark((VizMark) null).modern);
   }

   @Test
   void ofAnAssemblyIsLegacyWhenTheGateIsOffButItsMarkStays() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      TextVSAssemblyInfo marked = new TextVSAssemblyInfo();
      marked.setVizMark(VizMark.MODERN_DARK);
      assertTrue(VizContext.of(marked).modern);
      assertTrue(VizContext.isModern(marked));

      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      assertFalse(VizContext.of(marked).modern);
      assertFalse(VizContext.of(marked).dark);
      assertFalse(VizContext.isModern(marked));
      assertSame(VizMark.MODERN_DARK, marked.getVizMark(), "the mark is never cleared");
      assertTrue(VizContext.ofMark(marked).modern, "the mark-only reader still sees it");
      assertTrue(VizContext.ofMark(marked).dark);
      assertTrue(VizContext.ofRestore(marked).modern, "a restore seeds under the mark");

      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      assertTrue(VizContext.of(marked).modern, "switch back on, modern again");
   }

   @Test
   void ofAMarkIsModernWhenTheGateIsOn() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      assertTrue(VizContext.of(VizMark.MODERN_LIGHT).modern);
      assertFalse(VizContext.of(VizMark.MODERN_LIGHT).dark);
      assertTrue(VizContext.of(VizMark.MODERN_DARK).dark);
   }

   @Test
   void ofAnAbsentMarkIsLegacy() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      assertFalse(VizContext.of((VizMark) null).modern, "unmarked is never modern");
   }

   @Test
   void ofAnAssemblyReadsItsMark() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      TextVSAssemblyInfo unmarked = new TextVSAssemblyInfo();
      assertFalse(VizContext.of(unmarked).modern);

      TextVSAssemblyInfo marked = new TextVSAssemblyInfo();
      marked.setVizMark(VizMark.MODERN_DARK);
      assertTrue(VizContext.of(marked).modern);
      assertTrue(VizContext.of(marked).dark);
   }

   @Test
   void ofANullAssemblyIsLegacy() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      assertFalse(VizContext.of((VSAssemblyInfo) null).modern);
   }

   @Test
   void ofGateNeverReturnsTheLegacySingletonEvenWhenGateIsOff() {
      // descriptor font lines compare identity against LEGACY to mean "is a viewsheet chart" -
      // a value-equal instance must still count as one
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      assertNotSame(VizContext.LEGACY, VizContext.ofGate());
   }

   @Test
   void ofANullMarkNeverReturnsTheLegacySingleton() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      assertNotSame(VizContext.LEGACY, VizContext.of((VizMark) null));
   }

   @Test
   void densityAlwaysComesFromTheOrgNotTheMark() {
      // density is a live preference; the mark decides only whether an assembly honours it
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.density", "compact");
      assertEquals("compact", VizContext.of(VizMark.MODERN_LIGHT).density);
      assertEquals("compact", VizContext.of((VizMark) null).density);
   }

   @Test
   void aSheetsOwnDensityOverridesTheOrg() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setVizDensity("dense");
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      vs.addAssembly(text);

      assertEquals("dense", VizContext.of(text.getVSAssemblyInfo()).density);
   }

   @Test
   void aSheetWithNoDensityFallsBackToTheOrg() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      vs.addAssembly(text);

      assertEquals("comfortable", VizContext.of(text.getVSAssemblyInfo()).density);
   }

   @Test
   void anAssemblyWithNoSheetFallsBackToTheOrg() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");

      assertEquals("comfortable", VizContext.of(new TextVSAssemblyInfo()).density);
   }

   @Test
   void embeddedContentTakesTheOutermostSheetsDensity() {
      SreeEnv.setProperty("viewsheet.density", "dense");
      Viewsheet outer = new Viewsheet();
      outer.getViewsheetInfo().setVizDensity("comfortable");

      Viewsheet embedded = new Viewsheet();
      embedded.getViewsheetInfo().setVizDensity("compact");
      embedded.getVSAssemblyInfo().setName("EmbeddedVS");
      TextVSAssembly text = new TextVSAssembly(embedded, "InnerText");
      embedded.addAssembly(text);
      outer.addAssembly(embedded);

      assertEquals("comfortable", VizContext.of(text.getVSAssemblyInfo()).density,
                   "the page's density, not the embedded asset's");
   }

   @Test
   void thatSameSheetEditedStandaloneTakesItsOwnDensity() {
      SreeEnv.setProperty("viewsheet.density", "dense");
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setVizDensity("compact");
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      vs.addAssembly(text);

      assertEquals("compact", VizContext.of(text.getVSAssemblyInfo()).density,
                   "outermost when opened on its own");
   }

   @Test
   void aTransitionCarriesTheSheetsDensity() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setVizDensity("dense");

      VizContext ctx = VizContext.ofTransition(vs, VizMark.MODERN_LIGHT);

      assertEquals("dense", ctx.density);
      assertTrue(ctx.transition);
      assertTrue(ctx.modern);
   }
}
