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
package inetsoft.report.io.viewsheet.ppt;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSTableStructureDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A text box's fill blends against white, so the card tint is flattened over the sheet's page
 * before a modern card is written, and a modern cell's translucent fill over that card.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PPTCardFillTest {
   private static final Color AUTHOR_CARD = new Color(0xDDEEFF);
   private PPTVSExporter exporter;

   @BeforeEach
   void setUp() throws Exception {
      PPTContext context = Mockito.mock(PPTContext.class);
      Mockito.when(context.getSlideShow()).thenReturn(new XMLSlideShow());
      exporter = new PPTVSExporter(context, new ByteArrayOutputStream());
      Field f = PPTVSExporter.class.getDeclaredField("coordinator");
      f.setAccessible(true);
      f.set(exporter, new PPTCoordinateHelper());
   }

   @Test
   void aDarkModernTableTakesTheTintOverThePage() {
      Viewsheet vs = modernSheet(VizMark.MODERN_DARK);
      assertEquals("1C1B1F", hex(
         vs.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH).getBackground()), "modern page");
      Color bg = preparedBackground(vs);

      assertEquals("313034", hex(bg));
      assertEquals(255, bg.getAlpha());
   }

   @Test
   void aBlackSheetIsTheBackdrop() {
      Viewsheet vs = modernSheet(VizMark.MODERN_DARK);
      vs.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH)
         .getUserDefinedFormat().setBackgroundValue("#000000");
      Color bg = preparedBackground(vs);

      assertEquals("1A1A1A", hex(bg));
      assertEquals(255, bg.getAlpha());
   }

   @Test
   void aLightModernTableStaysWhiteOnABlackSheet() {
      Viewsheet vs = modernSheet(VizMark.MODERN_LIGHT);
      vs.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH)
         .getUserDefinedFormat().setBackgroundValue("#000000");
      Color bg = preparedBackground(vs);

      assertEquals("FFFFFF", hex(bg));
      assertEquals(255, bg.getAlpha());
   }

   // a text box's fill blends against white, so a translucent fill is flattened over the card

   @Test
   void aLightModernGrandTotalIsFlattenedOverAnAuthorsCard() {
      Color total = VSTableStructureDefaults.tableTotalBackground(
         VizContext.of(VizMark.MODERN_LIGHT));
      assertEquals("D7E6F4", writtenFill(VizMark.MODERN_LIGHT, AUTHOR_CARD, total));
   }

   @Test
   void aDarkModernZebraRowIsFlattenedOverTheDarkCard() {
      Color stripe = VSTableStructureDefaults.tableZebraBackground(
         VizContext.of(VizMark.MODERN_DARK));
      assertEquals("37363A", writtenFill(VizMark.MODERN_DARK, null, stripe), "the stripe over 313034");
   }

   @Test
   void aLegacyTranslucentCellFillBlendsAgainstWhiteAsBefore() {
      assertEquals("F2F2F2", writtenFill(null, AUTHOR_CARD, new Color(0xAA, 0xAA, 0xAA, 38)));
   }

   /** The fill written for one cell, on the seeded card or on one the author coloured. */
   private String writtenFill(VizMark mark, Color card, Color fill) {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setVizMark(mark);
      vs.getVSAssemblyInfo().initDefaultFormat();
      TableVSAssembly table = new TableVSAssembly(vs, "Table1");
      table.initDefaultFormat();
      vs.addAssembly(table);

      if(card != null) {
         table.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setBackground(card);
      }

      exporter.prepareAssembly(table);

      VSCompositeFormat cell = new VSCompositeFormat();
      cell.getUserDefinedFormat().setBackground(fill);
      cell.getUserDefinedFormat().setAlpha(Math.round(fill.getAlpha() * 100 / 255f));
      assertEquals(fill.getAlpha(), cell.getBackground().getAlpha(), "precondition: the fill");

      XSLFSlide slide = new XMLSlideShow().createSlide();
      PPTTableHelper helper = new PPTTableHelper(slide, new PPTCoordinateHelper(), vs, table);
      helper.writeTableCell(0, 0, new Dimension(1, 1), new Rectangle2D.Double(0, 0, 80, 20),
                            0, 0, cell, "x", "x", null, table.getVSAssemblyInfo().getFormat(),
                            new Rectangle(0, 0, 1, 1), null);

      XSLFTextBox box = (XSLFTextBox) slide.getShapes().get(0);
      return hex(box.getFillColor());
   }

   private static Viewsheet modernSheet(VizMark mark) {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setVizMark(mark);
      vs.getVSAssemblyInfo().initDefaultFormat();
      return vs;
   }

   private Color preparedBackground(Viewsheet vs) {
      TableVSAssembly table = new TableVSAssembly(vs, "Table1");
      table.initDefaultFormat();
      vs.addAssembly(table);
      VSCompositeFormat format = table.getVSAssemblyInfo().getFormat();
      exporter.prepareAssembly(table);
      return format.getBackground();
   }

   private static String hex(Color color) {
      return String.format("%06X", color.getRGB() & 0xFFFFFF);
   }
}
