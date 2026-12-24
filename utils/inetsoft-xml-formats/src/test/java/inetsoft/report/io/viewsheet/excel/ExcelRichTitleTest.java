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
package inetsoft.report.io.viewsheet.excel;

import inetsoft.report.StyleConstants;
import inetsoft.report.StyleFont;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Font;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The grid rows of 20 pixels a rich title gets in an Excel sheet, and its text when it fails.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ExcelRichTitleTest {
   @Test
   void theLaneSetsTheRowsWhenTheLinesFit() {
      assertEquals(1, rows(FONT, 400, 20, ROOM, "One"));
      assertEquals(2, rows(FONT, 400, 46, ROOM, "One", "Two"));
      assertEquals(13, rows(FONT, 400, 260, ROOM, "One"));
      assertEquals(1, rows(FONT, 400, 20, ROOM), "no lines");
   }

   @Test
   void theRowsGrowWithTheLines() {
      assertEquals(4, rows(FONT, 400, 16, ROOM, "One", "Two", "Three", "Four"));
      assertEquals(4, rows(new StyleFont("Arial", Font.PLAIN, 11), 400, 16, ROOM,
                           "One", "Two", "Three", "Four"), "12 points a line");
      assertEquals(2, rows(new StyleFont("Arial", Font.PLAIN, 20), 400, 20, ROOM, "One"),
                   "a line taller than a grid row");
   }

   @Test
   void aLongLineBreaksAtItsWords() {
      String line = "At-Risk Subscriptions of every region and segment";

      assertEquals(1, rows(FONT, 400, 20, ROOM, line));
      assertEquals(2, rows(FONT, 300, 20, ROOM, line));
      assertEquals(5, rows(FONT, 130, 20, ROOM, "Subscriptions Subscriptions Subscriptions " +
                           "Subscriptions Subscriptions"), "one word a line");
      assertTrue(rows(FONT, 60, 20, ROOM, "x".repeat(60)) > 5, "a word is broken");
   }

   @Test
   void theRoomOfTheCardIsTheLimit() {
      assertEquals(3, rows(FONT, 400, 200, 79, "One"));
      assertEquals(1, rows(FONT, 400, 200, -30, "One", "Two"));
   }

   @Test
   void aTitleOfOneRowKeepsItsFormat() {
      VSCompositeFormat format = new VSCompositeFormat();

      assertSame(format, ExcelRichTitle.getCellFormat(format, 20, false));
      assertTrue(ExcelRichTitle.getCellFormat(format, 40, false).isWrapping());
      assertFalse(format.isWrapping(), "the table's own format");
      assertNull(ExcelRichTitle.getCellFormat(null, 40, true));
   }

   @Test
   void aCutTitleShowsItsFirstLines() {
      VSCompositeFormat format = new VSCompositeFormat();
      format.getUserDefinedFormat().setAlignmentValue(
         StyleConstants.H_RIGHT | StyleConstants.V_CENTER);

      assertEquals(StyleConstants.H_RIGHT | StyleConstants.V_CENTER,
                   ExcelRichTitle.getCellFormat(format, 40, false).getAlignment());

      for(int height : new int[] { 20, 40 }) {
         VSCompositeFormat cut = ExcelRichTitle.getCellFormat(format, height, true);
         assertTrue(cut.isWrapping(), "height " + height);
         assertEquals(StyleConstants.H_RIGHT | StyleConstants.V_TOP, cut.getAlignment());
      }

      assertEquals(StyleConstants.H_RIGHT | StyleConstants.V_CENTER, format.getAlignment(),
                   "the table's own format");
   }

   @Test
   void aTitleWhoseLinesFailIsItsOneLineTextOrEmpty() {
      TableVSAssemblyInfo info = mock(TableVSAssemblyInfo.class);
      PoiExcelVSExporter exporter =
         new PoiExcelVSExporter(mock(ExcelContext.class), new ByteArrayOutputStream());
      when(info.getRichTitleLines()).thenThrow(new IllegalStateException("lines"));
      when(info.getTitle()).thenReturn("One line").thenReturn(null)
         .thenThrow(new IllegalStateException("title"));

      assertEquals("One line", exporter.getTableTitleText(info));
      assertEquals("", exporter.getTableTitleText(info));
      assertEquals("", exporter.getTableTitleText(info));
      assertEquals(20, exporter.getRichTitleHeight(info, 400, 400, ROOM), "the rows go on");
   }

   @Test
   void aCancelledExportStops() {
      TableVSAssemblyInfo info = mock(TableVSAssemblyInfo.class);
      PoiExcelVSExporter exporter =
         new PoiExcelVSExporter(mock(ExcelContext.class), new ByteArrayOutputStream());
      when(info.getRichTitleLines()).thenThrow(new CancellationException());

      assertThrows(CancellationException.class, () -> exporter.getTableTitleText(info));
   }

   private static int rows(Font font, int width, int lane, int room, String... lines) {
      return ExcelRichTitle.getRowCount(List.of(lines), font, width, lane, room);
   }

   private static final Font FONT = new StyleFont("Arial", Font.BOLD, 14);
   private static final int ROOM = Integer.MAX_VALUE;
}
