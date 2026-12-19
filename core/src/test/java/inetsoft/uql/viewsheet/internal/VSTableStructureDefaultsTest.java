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

import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSTableStructureDefaultsTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
   }

   // pins the modern structure palette; the values are overlaid onto the Default Style clone in
   // DataVSAQuery, so a change here is an export-visible change and must be intentional
   @Test
   void gridlineColorValue() {
      assertEquals(0xD6D2C8, rgb(VSTableStructureDefaults.gridlineColor(VizContext.ofGate())));
   }

   @Test
   void headerBackgroundValue() {
      assertEquals(0xDEDCD7, rgb(VSTableStructureDefaults.headerBackground(VizContext.ofGate())));
   }

   @Test
   void headerForegroundValue() {
      assertEquals(0x55534B, rgb(VSTableStructureDefaults.headerForeground(VizContext.ofGate())));
   }

   @Test
   void headerSeparatorValue() {
      // stronger than the gridline so the header rule reads as a hierarchy step
      assertEquals(0xC7C4BB, rgb(VSTableStructureDefaults.headerSeparator(VizContext.ofGate())));
   }

   @Test
   void totalBackgroundValue() {
      assertEquals(0xD6D3CC, rgb(VSTableStructureDefaults.totalBackground(VizContext.ofGate())));
   }

   @Test
   void subtotalBackgroundValue() {
      // interior group subtotals; lighter than the grand-total band so the total hierarchy reads
      assertEquals(0xDAD8D2, rgb(VSTableStructureDefaults.subtotalBackground(VizContext.ofGate())));
   }

   // the table structure accessors: light is quiet, dark equals the accessors above
   @Test
   void tableStructureLightValues() {
      VizContext ctx = VizContext.ofGate();
      assertEquals(0xECE9E3, rgb(VSTableStructureDefaults.tableGridline(ctx)));
      assertEquals(0xE0DDD5, rgb(VSTableStructureDefaults.tableRowHeaderRule(ctx)));
      assertEquals(0xBDB9AE, rgb(VSTableStructureDefaults.tableHeaderSeparator(ctx)));
      assertFalse(VSTableStructureDefaults.tableHasVerticalRules(ctx));
      assertEquals(0, VSTableStructureDefaults.tableHeaderBackground(ctx).getAlpha());
      assertEquals(0, VSTableStructureDefaults.tableSubtotalBackground(ctx).getAlpha());
      assertEquals(0, VSTableStructureDefaults.tableZebraBackground(ctx).getAlpha());
      Color total = VSTableStructureDefaults.tableTotalBackground(ctx);
      assertEquals(0x887C64, rgb(total));
      assertEquals(18, total.getAlpha(), "the one pale tint, 7%");
   }

   @Test
   void tableStructureDarkIsUnchanged() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      VizContext ctx = VizContext.ofGate();
      assertEquals(VSTableStructureDefaults.gridlineColor(ctx),
                   VSTableStructureDefaults.tableGridline(ctx));
      assertEquals(VSTableStructureDefaults.headerSeparator(ctx),
                   VSTableStructureDefaults.tableHeaderSeparator(ctx));
      assertEquals(VSTableStructureDefaults.headerSeparator(ctx),
                   VSTableStructureDefaults.tableRowHeaderRule(ctx));
      assertEquals(VSTableStructureDefaults.headerBackground(ctx),
                   VSTableStructureDefaults.tableHeaderBackground(ctx));
      assertEquals(VSTableStructureDefaults.totalBackground(ctx),
                   VSTableStructureDefaults.tableTotalBackground(ctx));
      assertEquals(VSTableStructureDefaults.subtotalBackground(ctx),
                   VSTableStructureDefaults.tableSubtotalBackground(ctx));
      assertEquals(VSTableStructureDefaults.zebraBackground(ctx),
                   VSTableStructureDefaults.tableZebraBackground(ctx));
      assertTrue(VSTableStructureDefaults.tableHasVerticalRules(ctx));
   }

   @Test
   void gridlineColorDark() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertEquals(0x4A484F, rgb(VSTableStructureDefaults.gridlineColor(VizContext.ofGate())));
   }

   @Test
   void headerBackgroundDark() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertEquals(0x38383A, rgb(VSTableStructureDefaults.headerBackground(VizContext.ofGate())));
   }

   @Test
   void headerForegroundDark() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertEquals(0xCAC4D0, rgb(VSTableStructureDefaults.headerForeground(VizContext.ofGate())));
   }

   @Test
   void structuralBandsDark() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      VizContext ctx = VizContext.ofGate();
      assertEquals(0x544F5A, rgb(VSTableStructureDefaults.headerSeparator(ctx)));
      assertEquals(0x404042, rgb(VSTableStructureDefaults.totalBackground(ctx)));
      assertEquals(0x3C3C3E, rgb(VSTableStructureDefaults.subtotalBackground(ctx)));
   }

   @Test
   void zebraIsTheTranslucentTintInBothModes() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      Color light = VSTableStructureDefaults.zebraBackground(VizContext.ofGate());
      assertEquals(0x887C64, light.getRGB() & 0xFFFFFF);
      assertEquals(23, light.getAlpha());
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertEquals(13, VSTableStructureDefaults.zebraBackground(VizContext.ofGate()).getAlpha());
   }

   @Test
   void darkBodyIsTransparent() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertNull(VSTableStructureDefaults.bodyBackground(VizContext.ofGate()));
   }

   @Test
   void bandForegroundNullInLightModern() {
      // light bands keep their default dark-on-light text, so no band foreground is imposed
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      assertNull(VSTableStructureDefaults.bandForeground(VizContext.ofGate()));
   }

   @Test
   void bandForegroundDark() {
      // dark bands need a light text lift (= header foreground) to avoid dark-on-dark totals
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertEquals(0xCAC4D0, rgb(VSTableStructureDefaults.bandForeground(VizContext.ofGate())));
   }

   @Test
   void bodyInteriorNullInLightModern() {
      // light/legacy keep the shipped body text and a transparent body
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      VizContext ctx = VizContext.ofGate();
      assertNull(VSTableStructureDefaults.bodyForeground(ctx));
      assertNull(VSTableStructureDefaults.bodyBackground(ctx));
   }

   @Test
   void bodyInteriorDark() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      VizContext ctx = VizContext.ofGate();
      assertEquals(0xE6E0E9, rgb(VSTableStructureDefaults.bodyForeground(ctx)));
      assertNull(VSTableStructureDefaults.bodyBackground(ctx));
      assertEquals(0xAAAAAA, rgb(VSTableStructureDefaults.zebraBackground(ctx)));
   }

   @Test
   void darkInertWithoutModern() {
      // dark set but modern off => still light-modern constants are irrelevant; isDark() is false
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertEquals(0xD6D2C8, rgb(VSTableStructureDefaults.gridlineColor(VizContext.ofGate())));
   }

   @Test
   void lightAndDarkDifferOnTheHeaderAndBody() {
      // of(VizMark) ignores the gate: modern = mark != null, and the mark alone carries dark
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      VizContext light = VizContext.of(VizMark.MODERN_LIGHT);
      VizContext dark = VizContext.of(VizMark.MODERN_DARK);

      assertNotEquals(VSTableStructureDefaults.headerBackground(light),
                      VSTableStructureDefaults.headerBackground(dark));
      assertNotEquals(VSTableStructureDefaults.zebraBackground(light),
                      VSTableStructureDefaults.zebraBackground(dark));
      assertNotEquals(VSTableStructureDefaults.gridlineColor(light),
                      VSTableStructureDefaults.gridlineColor(dark));
   }

   @Test
   void everyGetterAnswersForALightContextWithoutReadingTheGate() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      VizContext light = VizContext.of(VizMark.MODERN_LIGHT);
      assertNotNull(VSTableStructureDefaults.headerForeground(light));
      assertNotNull(VSTableStructureDefaults.headerSeparator(light));
      assertNotNull(VSTableStructureDefaults.totalBackground(light));
      assertNotNull(VSTableStructureDefaults.subtotalBackground(light));
      // band/body keep the shipped default (null) in light by design; still gate-independent
      assertNull(VSTableStructureDefaults.bandForeground(light));
      assertNull(VSTableStructureDefaults.bodyForeground(light));
      assertNotNull(VSTableStructureDefaults.zebraBackground(light));
   }

   private static int rgb(Color c) {
      return c.getRGB() & 0xFFFFFF;
   }
}
