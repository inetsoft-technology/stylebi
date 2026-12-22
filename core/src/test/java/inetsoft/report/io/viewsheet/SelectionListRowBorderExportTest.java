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

import inetsoft.report.StyleConstants;
import inetsoft.report.TableDataPath;
import inetsoft.report.io.viewsheet.pdf.*;
import inetsoft.report.io.viewsheet.svg.*;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Which side borders of the card a PDF or SVG (and PNG) export draws on the rows of a selection
 * list. A row moved inside the card inset takes none of them; a row of an unmarked list, which
 * has no inset, keeps what it always drew. The helpers and the coordinate helpers are real, with
 * only the draw calls stubbed. Redmine #84934.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SelectionListRowBorderExportTest {
   enum Output { PDF, SVG }

   // both parities of the number of rows: an odd count is the one that drew the line
   @ParameterizedTest
   @ValueSource(ints = { 1, 2, 3, 4 })
   void insetRowsTakeNoCardSideBorder(int values) {
      for(Output output : Output.values()) {
         List<Row> rows = export(output, list(VizMark.MODERN_LIGHT, values, 1, false, true));

         assertEquals(values, rows.size(), output.name());
         assertTrue(rows.get(0).x() > CARD_X, "the rows are inside the card inset");
         assertNoSideBorders(rows, output);
      }
   }

   @ParameterizedTest
   @ValueSource(ints = { 2, 3 })
   void insetRowsOfADarkListTakeNoAuthorBorder(int values) {
      for(Output output : Output.values()) {
         List<Row> rows = export(output, list(VizMark.MODERN_DARK, values, 1, true, true));

         assertEquals(values, rows.size(), output.name());
         assertNoSideBorders(rows, output);
      }
   }

   @ParameterizedTest
   @ValueSource(ints = { 3, 4 })
   void insetRowsInTwoColumnsTakeNoCardSideBorder(int values) {
      for(Output output : Output.values()) {
         List<Row> rows = export(output, list(VizMark.MODERN_LIGHT, values, 2, true, true));

         assertEquals(values, rows.size(), output.name());
         assertNoSideBorders(rows, output);
      }
   }

   @ParameterizedTest
   @EnumSource(Output.class)
   void bordersSetOnTheCellsStay(Output output) {
      SelectionListVSAssembly list = list(VizMark.MODERN_LIGHT, 3, 1, false, true);
      SelectionListVSAssemblyInfo info = (SelectionListVSAssemblyInfo) list.getVSAssemblyInfo();

      for(SelectionValue value : info.getSelectionList().getSelectionValues()) {
         setBorders(value.getFormat(), Color.BLUE);
      }

      List<Row> rows = export(output, list);

      assertEquals(3, rows.size());

      for(Row row : rows) {
         assertEquals(StyleConstants.THIN_LINE, row.left());
         assertEquals(StyleConstants.THIN_LINE, row.right());
      }
   }

   // unchanged output: one column draws the right side only when the row count is odd
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void unmarkedOneColumnRowsAreUnchanged(boolean titleVisible) {
      for(Output output : Output.values()) {
         for(int values = 1; values <= 4; values++) {
            List<Row> rows = export(output, list(null, values, 1, true, titleVisible));
            int right = values % 2 == 1 ? StyleConstants.THIN_LINE : 0;

            assertEquals(values, rows.size(), output.name());

            for(Row row : rows) {
               assertEquals(0, row.left(), output + " " + values);
               assertEquals(right, row.right(), output + " " + values);
            }
         }
      }
   }

   // unchanged output: PDF draws the right side on the right column, SVG on none
   @ParameterizedTest
   @ValueSource(ints = { 3, 4 })
   void unmarkedTwoColumnRowsAreUnchanged(int values) {
      for(Output output : Output.values()) {
         List<Row> rows = export(output, list(null, values, 2, true, true));

         assertEquals(values, rows.size(), output.name());

         for(int i = 0; i < rows.size(); i++) {
            boolean rightColumn = output == Output.PDF && i % 2 == 1;

            assertEquals(0, rows.get(i).left(), output + " row " + i);
            assertEquals(rightColumn ? StyleConstants.THIN_LINE : 0, rows.get(i).right(),
                         output + " row " + i);
         }
      }
   }

   private void assertNoSideBorders(List<Row> rows, Output output) {
      for(Row row : rows) {
         assertEquals(0, row.left(), output + " " + row);
         assertEquals(0, row.right(), output + " " + row);
      }
   }

   private SelectionListVSAssembly list(VizMark mark, int count, int columns,
                                        boolean authorBorder, boolean titleVisible)
   {
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "SelectionList1");
      vs.addAssembly(list);
      SelectionListVSAssemblyInfo info = (SelectionListVSAssemblyInfo) list.getVSAssemblyInfo();
      info.setPixelOffset(new Point(CARD_X, 60));
      info.setPixelSize(new Dimension(160, 160));
      info.setTitleVisibleValue(titleVisible);
      info.setColumnCount(columns);

      // the product's own seed, as creation on a modern organization runs it
      info.setVizMark(mark);
      ReflectionTestUtils.invokeMethod(info, "seedChromeDefaults", VizContext.of(info));

      if(authorBorder) {
         setBorders(info.getFormat(), Color.RED);
      }

      SelectionList values = new SelectionList();
      VSCompositeFormat cell =
         info.getFormatInfo().getFormat(new TableDataPath(-1, TableDataPath.DETAIL));

      for(int i = 0; i < count; i++) {
         SelectionValue value = new SelectionValue("V" + i, "V" + i);
         value.setFormat(cell == null ? new VSCompositeFormat() : cell.clone());
         values.addSelectionValue(value);
      }

      info.setSelectionList(values);
      return list;
   }

   private void setBorders(VSCompositeFormat format, Color color) {
      int line = StyleConstants.THIN_LINE;
      format.getUserDefinedFormat().setBorders(new Insets(line, line, line, line));
      format.getUserDefinedFormat().setBorderColors(new BorderColors(color, color, color, color));
   }

   // exports the list and records each row's side borders as they are when the row is drawn
   private List<Row> export(Output output, SelectionListVSAssembly list) {
      List<Row> rows = new ArrayList<>();
      Answer<Void> record = invocation -> {
         String text = invocation.getArgument(3);

         if(text != null && text.startsWith("V")) {
            Rectangle2D bounds = invocation.getArgument(0);
            VSCompositeFormat format = invocation.getArgument(2);
            Insets borders = format.getBorders();
            rows.add(new Row(bounds.getX(), borders == null ? 0 : borders.left,
                             borders == null ? 0 : borders.right));
         }

         return null;
      };
      VSSelectionListHelper helper;

      if(output == Output.PDF) {
         PDFCoordinateHelper coordinates = mock(PDFCoordinateHelper.class,
            withSettings().defaultAnswer(Mockito.CALLS_REAL_METHODS));
         coordinates.setViewsheet(list.getViewsheet());
         doAnswer(record).when(coordinates)
            .drawTextBox(any(), any(), any(), any(), anyBoolean(), any());
         doNothing().when(coordinates).drawTextBox(
            any(Rectangle2D.class), any(VSCompositeFormat.class), nullable(String.class));
         doNothing().when(coordinates).drawTextBox(
            any(Rectangle2D.class), any(VSCompositeFormat.class), nullable(String.class),
            anyBoolean());
         doNothing().when(coordinates).drawTextBox(
            any(Rectangle2D.class), any(Rectangle2D.class), any(VSCompositeFormat.class),
            nullable(String.class), anyBoolean());
         helper = new PDFSelectionListHelper(coordinates);
      }
      else {
         SVGCoordinateHelper coordinates = mock(SVGCoordinateHelper.class,
            withSettings().defaultAnswer(Mockito.CALLS_REAL_METHODS));
         coordinates.setViewsheet(list.getViewsheet());
         doAnswer(record).when(coordinates)
            .drawTextBox(any(), any(), any(), any(), anyBoolean(), any());
         doNothing().when(coordinates).drawTextBox(
            any(Rectangle2D.class), any(VSCompositeFormat.class), nullable(String.class));
         doNothing().when(coordinates).drawTextBox(
            any(Rectangle2D.class), any(VSCompositeFormat.class), nullable(String.class),
            anyBoolean());
         doNothing().when(coordinates).drawTextBox(
            any(Rectangle2D.class), any(Rectangle2D.class), any(VSCompositeFormat.class),
            nullable(String.class), anyBoolean());
         helper = new SVGSelectionListHelper(coordinates);
      }

      // the helpers ask the exporter only for the card inset, which every one of these formats
      // takes from AbstractVSExporter; SVGVSExporter needs the SVG plugin to be constructed
      helper.setExporter(new PDFVSExporter(null, null, null, null, new ByteArrayOutputStream()));

      helper.write(list);
      return rows;
   }

   private record Row(double x, int left, int right) {}

   private static final int CARD_X = 40;
}
