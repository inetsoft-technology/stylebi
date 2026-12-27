/*
 * This file is part of StyleBI.
 * Copyright (C) 2026 InetSoft Technology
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
package inetsoft.web.viewsheet.controller.table;

import inetsoft.report.TableLens;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.lens.AbstractTableLens;
import inetsoft.report.lens.AttributeTableLens;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import inetsoft.web.viewsheet.command.LoadTableDataCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82543: every reload of a table block (scroll, sort, refresh) recomputed the table-wide
 * "any row wrapped" flag and, for wrapped tables, the positions of every data row, so each
 * 100-row block cost time proportional to the whole table. The answers are now kept per
 * {@link VSTableLens} instance. These tests count the per-cell work of a reload (not wall
 * clock) and check that the command carries the same layout as a full recompute, including
 * a lens that is still loading, an in-place form-table edit and the lens invalidation hooks.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class BaseTableServiceRowLayoutCacheTest {
   private static final String NAME = "TableView1";
   private static final Font FONT = new Font("Dialog", Font.PLAIN, 10);
   private static final String LONG_TEXT =
      "a long cell text that cannot fit on one line of a narrow column and has to wrap " +
      "over several lines so the row becomes taller than the default row height";

   @Test
   void scrollReloadOfNonWrappedTableDoesNotScanEveryCell() throws Exception {
      int rows = 20_000;
      int cols = 10;
      Harness h = new Harness(new CountingLens(attr(new Synthetic(rows, cols))));

      LoadTableDataCommand open = h.load(0);
      h.lens.reset();
      LoadTableDataCommand scroll = h.load(10_000);

      // before the fix: rows x cols = 200,000 getFormat calls on every reload
      assertTrue(h.lens.formats < 50 * cols + 100 * cols,
                 "getFormat calls on a scroll reload: " + h.lens.formats);
      assertFalse(open.wrapped());
      assertFalse(scroll.wrapped());
      assertEquals(open.scrollHeight(), scroll.scrollHeight());
      assertEquals(rows - 1, scroll.dataRowCount());
      assertEquals(100, scroll.tableCells().length);
   }

   @Test
   void scrollReloadOfWrappedTableReusesRowPositions() throws Exception {
      int rows = 5_000;
      Synthetic data = new Synthetic(rows, 4);
      data.wrapRow = rows - 1;
      Harness h = new Harness(new CountingLens(attr(data)));

      LoadTableDataCommand open = h.load(0);
      h.lens.reset();
      LoadTableDataCommand scroll = h.load(2_500);

      // before the fix: getWrappedHeight for every data row and getFormat for every cell
      assertTrue(h.lens.wrappedHeights < 100, "getWrappedHeight calls: " + h.lens.wrappedHeights);
      assertTrue(h.lens.formats < 2_000, "getFormat calls: " + h.lens.formats);
      assertTrue(scroll.wrapped());
      assertArrayEquals(open.dataRowPositions(), scroll.dataRowPositions());
      assertArrayEquals(open.headerRowPositions(), scroll.headerRowPositions());
      assertEquals(open.scrollHeight(), scroll.scrollHeight());

      // the same layout as a full recompute on a new lens over the same data
      Synthetic data2 = new Synthetic(rows, 4);
      data2.wrapRow = rows - 1;
      LoadTableDataCommand fresh = new Harness(new CountingLens(attr(data2))).load(2_500);
      assertArrayEquals(fresh.dataRowPositions(), scroll.dataRowPositions());
      assertEquals(fresh.scrollHeight(), scroll.scrollHeight());
   }

   @Test
   void wrappedRowArrivingWhileLoadingTurnsWrappedOn() throws Exception {
      Synthetic data = new Synthetic(5_000, 4);
      data.available = 3_000;
      data.loaded = false;
      data.wrapRow = 4_000;
      Harness h = new Harness(new CountingLens(attr(data)));

      LoadTableDataCommand first = h.load(0);
      assertFalse(first.wrapped());

      data.available = 5_000;
      data.loaded = true;
      LoadTableDataCommand second = h.load(0);

      assertTrue(second.wrapped());
      assertEquals(4_999, second.dataRowCount());
      int[] expected = BaseTableService.getDataRowPositions(h.lens, true, 1, 4_999, h.info());
      assertArrayEquals(expected, second.dataRowPositions());
      assertEquals(expected[4_999], second.scrollHeight());
   }

   @Test
   void positionsExtendedWhileLoadingMatchFullRecompute() throws Exception {
      Synthetic data = new Synthetic(5_000, 4);
      data.available = 3_000;
      data.loaded = false;
      data.wrapRow = 1;
      Harness h = new Harness(new CountingLens(attr(data)));

      LoadTableDataCommand first = h.load(0);
      assertTrue(first.wrapped());
      assertEquals(2_999, first.dataRowCount());

      data.available = 5_000;
      data.loaded = true;
      h.lens.reset();
      LoadTableDataCommand second = h.load(0);

      // the row height array was sized while loading, so rows beyond it reuse the last
      // computed height; the extension must give exactly the full recompute's values
      int[] expected = BaseTableService.getDataRowPositions(h.lens, true, 1, 4_999, h.info());
      assertArrayEquals(expected, second.dataRowPositions());
      assertEquals(expected[4_999], second.scrollHeight());
      assertEquals(first.dataRowPositions()[2_999], second.dataRowPositions()[2_999]);
   }

   @Test
   void formCellEditChangesRowPositions() throws Exception {
      Synthetic data = new Synthetic(200, 3);
      // built the way ViewsheetSandbox.getFormTableLens builds it: every column a FormRef
      FormTableLens form = new FormTableLens(data);
      ColumnSelection columns = new ColumnSelection();

      for(int c = 0; c < data.getColCount(); c++) {
         columns.addAttribute(FormRef.toFormRef(new ColumnRef(new AttributeRef(null, "col" + c))));
      }

      form.setColumnSelection(columns);
      AttributeTableLens attr = new AttributeTableLens(form);
      attr.setFont(FONT);
      Harness h = new Harness(new CountingLens(attr));
      assertSame(form, h.lens.getFormTableLens());

      LoadTableDataCommand before = h.load(0);
      assertTrue(before.wrapped());

      // VSFormTableService edits the cached lens in place and reloads without resetDataMap
      form.setObject(2, 0, LONG_TEXT);
      form.setLabel(2, 0, LONG_TEXT);
      LoadTableDataCommand after = h.load(0);

      assertEquals(before.dataRowPositions()[1], after.dataRowPositions()[1]);
      assertTrue(after.dataRowPositions()[2] > before.dataRowPositions()[2],
                 "row after the edited row moves down: " + before.dataRowPositions()[2] +
                    " -> " + after.dataRowPositions()[2]);
      assertTrue(after.scrollHeight() > before.scrollHeight());
   }

   @Test
   void setRowHeightsDropsCachedPositions() throws Exception {
      Synthetic data = new Synthetic(1_000, 4);
      data.wrapRow = 1;
      Harness h = new Harness(new CountingLens(attr(data)));
      LoadTableDataCommand before = h.load(0);

      // ComposerVSTableService.changeRowHeight: new row height, then lens.setRowHeights(null)
      ((TableVSAssemblyInfo) h.table.getVSAssemblyInfo()).setDataRowHeight(40);
      h.lens.setRowHeights(null);
      LoadTableDataCommand after = h.load(0);

      assertTrue(after.scrollHeight() > before.scrollHeight(),
                 before.scrollHeight() + " -> " + after.scrollHeight());
      assertArrayEquals(BaseTableService.getDataRowPositions(h.lens, true, 1, 999, h.info()),
                        after.dataRowPositions());
   }

   @Test
   void invalidateAndSetTableDropCachedLayout() throws Exception {
      int rows = 1_000;
      Synthetic data = new Synthetic(rows, 4);
      data.wrapRow = rows - 1;
      Harness h = new Harness(new CountingLens(attr(data)));
      h.load(0);

      h.lens.reset();
      h.lens.invalidate();
      h.load(0);
      assertTrue(h.lens.wrappedHeights >= rows - 1,
                 "invalidate() recomputes positions: " + h.lens.wrappedHeights);

      h.lens.reset();
      h.lens.setTable(h.lens.getTable());
      h.load(0);
      assertTrue(h.lens.wrappedHeights >= rows - 1,
                 "setTable() recomputes positions: " + h.lens.wrappedHeights);
   }

   private static AttributeTableLens attr(TableLens base) {
      AttributeTableLens attr = new AttributeTableLens(base);
      attr.setFont(FONT);
      return attr;
   }

   private static final class Harness {
      Harness(CountingLens lens) throws Exception {
         this.lens = lens;
         Viewsheet vs = new Viewsheet();
         table = new TableVSAssembly(vs, NAME);
         table.setPixelSize(new Dimension(400, 300));
         vs.addAssembly(table);

         when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
         when(rvs.getViewsheet()).thenReturn(vs);
         when(rvs.isRuntime()).thenReturn(true);
         when(box.getVSTableLens(anyString(), anyBoolean(), anyFloat(), anyBoolean()))
            .thenReturn(lens);
         when(box.getViewsheet()).thenReturn(vs);
         when(box.getID()).thenReturn("bug82543");
      }

      LoadTableDataCommand load(int start) throws Exception {
         CommandDispatcher dispatcher = mock(CommandDispatcher.class);
         BaseTableService.loadTableData(rvs, NAME, 0, start, 100, "", dispatcher);
         ArgumentCaptor<ViewsheetCommand> captor = ArgumentCaptor.forClass(ViewsheetCommand.class);
         verify(dispatcher, atLeast(0)).sendCommand(anyString(), captor.capture());
         List<LoadTableDataCommand> commands = captor.getAllValues().stream()
            .filter(LoadTableDataCommand.class::isInstance)
            .map(LoadTableDataCommand.class::cast)
            .toList();
         assertEquals(1, commands.size(), "LoadTableDataCommand sent");
         return commands.get(0);
      }

      // the info the service computes the positions with
      TableVSAssemblyInfo info() {
         return (TableVSAssemblyInfo) table.getVSAssemblyInfo();
      }

      final CountingLens lens;
      final TableVSAssembly table;
      final RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      final ViewsheetSandbox box = mock(ViewsheetSandbox.class);
   }

   /** Synthetic data with one header row; can report itself as still loading. */
   private static final class Synthetic extends AbstractTableLens {
      Synthetic(int rows, int cols) {
         this.rows = rows;
         this.cols = cols;
         this.available = rows;
      }

      @Override
      public int getRowCount() {
         return loaded ? rows : -available - 1;
      }

      @Override
      public boolean moreRows(int row) {
         return row < available;
      }

      @Override
      public int getColCount() {
         return cols;
      }

      @Override
      public int getHeaderRowCount() {
         return 1;
      }

      @Override
      public Object getObject(int r, int c) {
         if(r == 0) {
            return "col" + c;
         }

         return r == wrapRow && c == 0 ? LONG_TEXT : (Object) Integer.valueOf(r * 31 + c);
      }

      @Override
      public boolean isLineWrap(int r, int c) {
         return wrapRow >= 0 && r == wrapRow;
      }

      @Override
      public Font getFont(int r, int c) {
         return FONT;
      }

      final int rows;
      final int cols;
      int available;
      boolean loaded = true;
      int wrapRow = -1;
   }

   private static final class CountingLens extends VSTableLens {
      CountingLens(TableLens table) {
         super(table);
      }

      void reset() {
         formats = 0;
         wrappedHeights = 0;
      }

      @Override
      public VSFormat getFormat(int r, int c, int spanRow) {
         formats++;
         return super.getFormat(r, c, spanRow);
      }

      @Override
      public int getWrappedHeight(int row, boolean flex) {
         wrappedHeights++;
         return super.getWrappedHeight(row, flex);
      }

      long formats;
      long wrappedHeights;
   }
}
