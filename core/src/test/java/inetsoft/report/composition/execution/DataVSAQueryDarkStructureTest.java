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
package inetsoft.report.composition.execution;

import inetsoft.report.StyleConstants;
import inetsoft.report.style.XTableStyle;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.test.XTableUtil;
import inetsoft.uql.viewsheet.internal.VSTableStructureDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Covers the dark-mode wiring of the Default-Style overlay in DataVSAQuery (the load-bearing,
 * export-visible table interior path): the shipped zebra stripe is a REGULAR Specification that wins
 * over body.background, so dark mode must recolor the spec itself. The color values
 * themselves are pinned by VSTableStructureDefaultsTest; this pins the overlay wiring.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DataVSAQueryDarkStructureTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
   }

   // a Default-Style stand-in carrying the shipped zebra (REGULAR) stripe
   private XTableStyle styleWithZebra() {
      XTableStyle style = new XTableStyle(XTableUtil.getDefaultTableLens());
      XTableStyle.Specification zebra = style.new Specification();
      zebra.setType(XTableStyle.Specification.REGULAR);
      zebra.setIndex(1);
      zebra.setRepeat(true);
      zebra.put("background", new Color(0xF5F5F5));
      style.addSpecification(zebra);
      return style;
   }

   private Color regularSpecBackground(XTableStyle style) {
      for(int i = 0; i < style.getSpecificationCount(); i++) {
         XTableStyle.Specification spec = style.getSpecification(i);

         if(spec.getType() == XTableStyle.Specification.REGULAR) {
            return (Color) spec.get("background");
         }
      }

      return null;
   }

   @Test
   void applyZebraRecolorsRegularSpecOnly() {
      XTableStyle style = styleWithZebra();
      XTableStyle.Specification total = style.new Specification();
      total.setType(XTableStyle.Specification.ROW_GROUP_TOTAL);
      total.setIndex(0);
      total.put("background", new Color(0xEEEAE1));
      style.addSpecification(0, total);

      DataVSAQuery.applyZebra(style, new Color(0x2D2B30));

      assertEquals(new Color(0x2D2B30), regularSpecBackground(style), "REGULAR zebra spec recolored");
      assertEquals(new Color(0xEEEAE1), total.get("background"), "non-REGULAR (group-total) spec untouched");
   }

   @Test
   void applyZebraNullIsNoOp() {
      XTableStyle style = styleWithZebra();
      DataVSAQuery.applyZebra(style, null);
      assertEquals(new Color(0xF5F5F5), regularSpecBackground(style), "null => shipped stripe unchanged");
   }

   @Test
   void applyModernTableStructureDarkRecolorsZebra() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      XTableStyle style = styleWithZebra();
      DataVSAQuery.applyModernTableStructure(style, VizContext.ofGate(),
                                             XTableUtil.getDefaultTableLens());
      assertEquals(VSTableStructureDefaults.zebraBackground(VizContext.ofGate()),
                   regularSpecBackground(style),
                   "dark zebra applied through the gated zebraBackground() accessor");
   }

   @Test
   void lightModernDrawsNoVerticalRulesButTheRowHeaderOne() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      XTableStyle style = styleWithZebra();
      DataVSAQuery.applyModernTableStructure(style, VizContext.ofGate(),
                                             XTableUtil.getDefaultTableLens());

      for(String key : new String[] { "body.col-border", "header-row.col-border",
                                      "trailer-row.col-border", "left-border.border",
                                      "right-border.border", "trailer-col.border" })
      {
         assertEquals(StyleConstants.NO_BORDER, style.get(key), key);
      }

      assertNull(style.get("header-col.border"), "the row-header rule keeps its default line");
   }

   @Test
   void darkModernKeepsItsVerticalRules() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      XTableStyle style = styleWithZebra();
      DataVSAQuery.applyModernTableStructure(style, VizContext.ofGate(),
                                             XTableUtil.getDefaultTableLens());

      for(String key : new String[] { "body.col-border", "header-row.col-border",
                                      "trailer-row.col-border", "left-border.border",
                                      "right-border.border", "trailer-col.border" })
      {
         assertNull(style.get(key), key + " is not written in dark");
      }
   }

   @Test
   void lightModernRemovesTheBandFillsAndTintsOnlyTheGrandTotal() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      XTableStyle style = styleWithZebra();
      VizContext ctx = VizContext.ofGate();
      DataVSAQuery.applyModernTableStructure(style, ctx, XTableUtil.getDefaultTableLens());

      for(String key : new String[] { "header-row.background", "header-col.background" }) {
         assertEquals(0, ((Color) style.get(key)).getAlpha(), key + " is not filled");
      }

      for(String key : new String[] { "trailer-row.background", "trailer-col.background" }) {
         Color total = (Color) style.get(key);
         assertTrue(total.getAlpha() > 0 && total.getAlpha() < 40, key + " is the one pale tint");
      }
   }

   @Test
   void lightModernTotalsTakeTheHeaderFontWhenTheStyleHasOne() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      XTableStyle style = styleWithZebra();
      java.awt.Font bold = new java.awt.Font("Dialog", java.awt.Font.BOLD, 11);
      style.put("header-row.font", bold);
      DataVSAQuery.applyModernTableStructure(style, VizContext.ofGate(),
                                             XTableUtil.getDefaultTableLens());

      assertEquals(bold, style.get("trailer-row.font"));
      assertEquals(bold, style.get("trailer-col.font"));
   }

   @Test
   void darkModernTotalsKeepTheirFont() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      XTableStyle style = styleWithZebra();
      java.awt.Font bold = new java.awt.Font("Dialog", java.awt.Font.BOLD, 11);
      style.put("header-row.font", bold);
      DataVSAQuery.applyModernTableStructure(style, VizContext.ofGate(),
                                             XTableUtil.getDefaultTableLens());

      assertNull(style.get("trailer-row.font"), "dark totals keep the shipped font");
      assertNull(style.get("trailer-col.font"), "dark totals keep the shipped font");
   }

   @Test
   void lightModernRecoloursTheZebraSpec() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      XTableStyle style = styleWithZebra();
      DataVSAQuery.applyModernTableStructure(style, VizContext.ofGate(),
                                             XTableUtil.getDefaultTableLens());
      Color stripe = regularSpecBackground(style);
      assertEquals(VSTableStructureDefaults.tableZebraBackground(VizContext.ofGate()), stripe);
      assertEquals(0, stripe.getAlpha(),
                   "light-modern turns the stripe off, and covers the shipped #F5F5F5");
   }

   private int groupTotalSpecCount(XTableStyle style) {
      int count = 0;

      for(int i = 0; i < style.getSpecificationCount(); i++) {
         int type = style.getSpecification(i).getType();

         if(type == XTableStyle.Specification.ROW_GROUP_TOTAL ||
            type == XTableStyle.Specification.COL_GROUP_TOTAL)
         {
            count++;
         }
      }

      return count;
   }

   @Test
   void aPlainLensGetsNoGroupSubtotalSpecs() {
      // the matchers return false for every cell without a crosstab, and findSpec walks the specs
      // per cell per attribute, so a plain table must not carry them at all
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      XTableStyle style = styleWithZebra();
      DataVSAQuery.applyModernTableStructure(style, VizContext.ofGate(),
                                             XTableUtil.getDefaultTableLens());
      assertEquals(0, groupTotalSpecCount(style), "no crosstab => no group-total specs");
      assertEquals(XTableStyle.Specification.REGULAR, style.getSpecification(0).getType(),
                   "the shipped zebra stripe is still the first spec findSpec reaches");
   }

   @Test
   void aCrosstabGetsBothAxesAtEveryLevel() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      XTableStyle style = styleWithZebra();
      DataVSAQuery.applyModernGroupSubtotals(style, null, VizContext.ofGate(), true);
      assertEquals(20, groupTotalSpecCount(style), "levels 0-9 on both axes");

      for(int i = 0; i < 20; i++) {
         int type = style.getSpecification(i).getType();
         assertTrue(type == XTableStyle.Specification.ROW_GROUP_TOTAL ||
                    type == XTableStyle.Specification.COL_GROUP_TOTAL,
                    "group-total specs precede the zebra stripe so they win on total cells");
      }
   }

   @Test
   void bandBorderColorsTakeTheSeparatorSoNoRuleIsLeftWhite() {
      for(boolean dark : new boolean[] { false, true }) {
         SreeEnv.setProperty("viewsheet.modernVisualization", "true");
         SreeEnv.setProperty("viewsheet.darkMode", dark ? "true" : "false");
         XTableStyle style = styleWithZebra();
         VizContext ctx = VizContext.ofGate();
         DataVSAQuery.applyModernTableStructure(style, ctx, XTableUtil.getDefaultTableLens());
         Color separator = VSTableStructureDefaults.tableHeaderSeparator(ctx);
         Color rowHeaderRule = VSTableStructureDefaults.tableRowHeaderRule(ctx);

         for(String key : new String[] { "header-row.bcolor", "trailer-row.bcolor",
                                         "trailer-col.bcolor" })
         {
            assertEquals(separator, style.get(key), key + (dark ? " dark" : " light"));
         }

         // the rule between a crosstab's row labels and its data is the quiet one in light
         assertEquals(rowHeaderRule, style.get("header-col.bcolor"), dark ? "dark" : "light");
      }
   }
}
