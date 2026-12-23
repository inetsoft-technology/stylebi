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
package inetsoft.report.io.viewsheet;

import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.report.io.viewsheet.html.HTMLVSExporter;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.internal.CalcTableVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.CrosstabVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.io.ByteArrayOutputStream;

import static inetsoft.report.io.viewsheet.TableExportFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The one height and width every format gives a table's title.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class TableTitlesTest {
   @Test
   void onlyAShrunkCardFollowsItsColumns() {
      TableDataVSAssemblyInfo info = table(COMFORTABLE, SIZE).getTableDataVSAssemblyInfo();
      int[] columns = { 100, 60 };

      assertEquals(400, TableTitles.getCardWidth(info, columns));

      info.setShrinkValue(true);
      assertEquals(100 + 60 + 32, TableTitles.getCardWidth(info, columns));
      assertEquals(400, TableTitles.getCardWidth(info, new int[] { 300, 300 }), "at most the table");
      assertEquals(400, TableTitles.getCardWidth(info, null));
      assertEquals(400, TableTitles.getCardWidth(info, new int[0]));

      assertEquals(100 + 60, TableTitles.getGridWidth(info, columns, 400), "without the padding");
      assertEquals(400, TableTitles.getGridWidth(info, new int[] { 300, 300 }, 400));
      assertEquals(400, TableTitles.getGridWidth(info, null, 400));
      info.setShrinkValue(false);
      assertEquals(400, TableTitles.getGridWidth(info, columns, 400));

      for(TableDataVSAssemblyInfo grid : new TableDataVSAssemblyInfo[] {
         new CrosstabVSAssemblyInfo(), new CalcTableVSAssemblyInfo() })
      {
         assertEquals(160, TableTitles.getGridWidth(grid, new int[] { 100, 60, 0 }, 400));
         assertEquals(400, TableTitles.getGridWidth(grid, new int[] { 300, 300 }, 400));
         assertEquals(400, TableTitles.getGridWidth(grid, new int[] { 0, 0 }, 400), "no columns");
      }
   }

   @Test
   void theFormatIsAskedForARichTitleOnly() {
      TableDataVSAssemblyInfo info = table(COMFORTABLE, SIZE).getTableDataVSAssemblyInfo();
      info.setVizMark(null);
      VSExporter exporter = mock(VSExporter.class);
      when(exporter.getRichTitleHeight(any(), anyInt(), anyInt(), anyInt())).thenReturn(77);

      assertEquals(info.getTitleHeight(), TableTitles.getHeight(info, null, COMFORTABLE, exporter));

      info.setRichTitle(wrapping());
      assertEquals(info.getTitleHeight(), TableTitles.getHeight(info, null, COMFORTABLE, exporter),
                   "a classic table draws the plain title");
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisible(false);
      assertEquals(0, TableTitles.getHeight(info, null, COMFORTABLE, exporter));
      verify(exporter, never()).getRichTitleHeight(any(), anyInt(), anyInt(), anyInt());

      info.setTitleVisible(true);
      assertEquals(77, TableTitles.getHeight(info, null, COMFORTABLE, exporter));
      verify(exporter).getRichTitleHeight(info, 400, 400, 250 - 32);
   }

   @Test
   void aRichTitleEndsInsideTheCard() {
      TableDataVSAssemblyInfo info = rich(COMFORTABLE).getTableDataVSAssemblyInfo();
      int height = info.getTitleHeight(120, true);

      assertTrue(height > 15, "premise: it is cut");
      assertEquals(height, exporter().getRichTitleHeight(info, 120, 120, 250));
      assertEquals(15, exporter().getRichTitleHeight(info, 120, 120, 15));
      assertEquals(0, exporter().getRichTitleHeight(info, 120, 120, -4));
   }

   // a helper is asked per cell, but the title is laid out for the drawn columns once
   @Test
   void aHelperMeasuresTheTitleOncePerTable() {
      TableVSAssembly table = rich(COMFORTABLE, 100, 60, 40);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setShrinkValue(true);
      VSExporter exporter = TableExportFixtures.exporter(COMFORTABLE, true);
      when(exporter.getRichTitleHeight(any(), anyInt(), anyInt(), anyInt())).thenReturn(33, 44);
      RecordingTableHelper helper = new RecordingTableHelper(table, exporter);
      VSTableLens lens = lens(table, 3);
      helper.calculateColumnsPosition(info, lens);
      int card = TableTitles.getCardWidth(info, helper.columnPixelW);

      assertEquals(232, card, "premise: the card is shrunk");
      assertEquals(33, helper.getDrawnTitleHeight(info));
      assertEquals(33, helper.getDrawnTitleHeight(info));
      verify(exporter, times(1)).getRichTitleHeight(info, card, 200, 250 - 32);

      // the same helper on another table
      helper.calculateColumnsPosition(info, lens);
      assertEquals(44, helper.getDrawnTitleHeight(info));

      info.setTitleVisible(false);
      assertEquals(0, helper.getDrawnTitleHeight(info));
   }

   @Test
   void anExpandedTableMeasuresTheTitleAtTheWidthItExpandsTo() {
      TableVSAssembly table = rich(NONE, 300, 300, 300);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setPixelSize(new Dimension(150, 250));
      int design = info.getTitleHeight(150, true);
      HTMLVSExporter exporter = exporter();

      int reserved = exporter.getExpandedTitleHeight(table, lens(table, 3));

      assertEquals(info.getTitleHeight(900, true), reserved);
      assertTrue(reserved < design, reserved + " " + design);

      exporter.expandTable(table, lens(table, 3), false);
      assertEquals(900, info.getPixelSize().width, "premise: the width it expands to");
   }

   @Test
   void anExpandedShrunkTableMeasuresTheTitleAtItsColumns() {
      TableVSAssembly table = rich(COMFORTABLE, 40, 40, 40);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setShrinkValue(true);
      int card = 120 + 32;

      assertEquals(info.getTitleHeight(card, true),
                   exporter().getExpandedTitleHeight(table, lens(table, 3)));
      assertTrue(info.getTitleHeight(card, true) > info.getTitleHeight(400, true),
                 "premise: it wraps in the shrunk card only");
   }

   // the card grows with the title, so nothing is cut
   @Test
   void anExpandedTitleIsNotCapped() {
      TableVSAssembly table = rich(COMFORTABLE);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(400);

      assertEquals(400, exporter().getExpandedTitleHeight(table, lens(table, 3)));
      info.setTitleVisible(false);
      assertEquals(0, exporter().getExpandedTitleHeight(table, lens(table, 3)));
   }

   // the title wraps in the shrunk card only, so it takes the room of a data row
   @Test
   void theRowsOfAShrunkTableAreThoseBelowItsWrappedTitle() {
      TableVSAssembly table = rich(COMFORTABLE, 40, 40, 40);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setShrinkValue(true);
      int lane = info.getTitleHeight(120 + 32, true);
      assertTrue(lane > info.getTitleHeight(), "premise: it wraps");
      HTMLVSExporter exporter = exporter();
      exporter.setMatchLayout(true);
      TableVSAssembly twin = table(COMFORTABLE, SIZE, 40, 40, 40);
      twin.getTableDataVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      twin.getTableDataVSAssemblyInfo().setTitleHeightValue(lane);
      int[] rows = new int[20];

      // whatever the height, so one of them is at the edge of a row
      for(int i = 0; i < rows.length; i++) {
         Dimension size = new Dimension(400, 250 + i);
         info.setPixelSize(size);
         twin.getTableDataVSAssemblyInfo().setPixelSize(size);
         rows[i] = exporter.getRegionRowCount(table, lens(table, 30));
         assertEquals(exporter.getRegionRowCount(twin, lens(twin, 30)), rows[i], "" + size);
      }

      assertTrue(rows[19] > rows[0] && rows[0] > 1, "premise: the height matters");
   }

   @Test
   void anExpandedPlainTitleKeepsItsHeight() {
      TableVSAssembly table = table(COMFORTABLE, SIZE);
      assertEquals(table.getTableDataVSAssemblyInfo().getTitleHeight(),
                   exporter().getExpandedTitleHeight(table, lens(table, 3)));
   }

   private static HTMLVSExporter exporter() {
      return new HTMLVSExporter(new ByteArrayOutputStream());
   }

   private static TableVSAssembly rich(java.awt.Insets inset, double... widths) {
      TableVSAssembly table = table(inset, SIZE, widths);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setUserTitleHeight(false);
      info.setRichTitle(wrapping());
      assertTrue(info.isRichTitleActive(), "premise");
      return table;
   }

   // three rows, the first of one line or, in a narrow card, two
   private static RichTitle wrapping() {
      RichTitle title = RichTitleTestHost.title(
         new TextRun("title", "At-Risk Subscriptions of every region and segment"));
      title.getCells().get(0).setMaxLines(2);

      for(int i = 1; i < 3; i++) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         TitleCell cell = new TitleCell(i, 0);
         cell.getRuns().add(new TextRun("r" + i, "Row " + i));
         title.getCells().add(cell);
      }

      return title;
   }

   private static final Dimension SIZE = new Dimension(400, 250);
}
