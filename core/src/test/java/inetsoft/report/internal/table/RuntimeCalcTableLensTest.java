/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.report.internal.table;

import inetsoft.report.BaseLayout;
import inetsoft.report.CellBinding;
import inetsoft.report.TableCellBinding;
import inetsoft.report.TableDataDescriptor;
import inetsoft.report.TableDataPath;
import inetsoft.report.TableLayout;
import inetsoft.report.internal.binding.OrderInfo;
import inetsoft.report.lens.CalcTableLens;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.XTable;
import inetsoft.uql.viewsheet.CalcTableVSAssembly;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
public class RuntimeCalcTableLensTest {
   @Test
   public void testSerialize() throws Exception {
      RuntimeCalcTableLens originalTable = new RuntimeCalcTableLens(
         new CalcTableLens(XTableUtil.getDefaultTableLens()));
      RuntimeCalcTableLens.IndexMap colMap = new RuntimeCalcTableLens.IndexMap(originalTable.getColCount());
      originalTable.setColMap(colMap);
      CalcCellContext calcCellContext = new CalcCellContext();
      originalTable.addCalcColumn(0, calcCellContext);
      XTable deserializedTable = TestSerializeUtils.serializeAndDeserialize(originalTable);
      Assertions.assertEquals(RuntimeCalcTableLens.class, deserializedTable.getClass());
   }

   /**
    * Bug: a GROUP cell bound to a numeric column (with the date option left at its
    * unconditional default of DAY_DATE_GROUP) must not have a date format auto-applied.
    * Doing so makes createXFormatInfo() report a "yyyy-MM-dd" date format for the cell,
    * and DateFormat.format(Object) treats the numeric value as epoch-millis, rendering
    * e.g. EMPLOYEE_ID=5 as a date near 1970-01-01.
    */
   @Test
   public void testNoAutoDateFormatForNumericGroupColumn() {
      DefaultTableLens data = new DefaultTableLens(new Object[][] {
         { "EMPLOYEE_ID" },
         { 5 }
      });

      TableLayout layout = new TableLayout();
      layout.setColCount(1);
      TableDataDescriptor desc = data.getDescriptor();
      TableDataPath rpath = desc.getRowDataPath(0);
      BaseLayout.Region region = layout.new Region();
      region.setRowCount(1);
      layout.addRegion(rpath, region);

      TableCellBinding cell = new TableCellBinding(CellBinding.BIND_COLUMN, "EMPLOYEE_ID");
      cell.setBType(TableCellBinding.GROUP);
      // a freshly-created OrderInfo defaults its date option to DAY_DATE_GROUP
      // (OrderInfo's constructor), matching how a real GROUP cell's binding
      // ends up with an unset-but-non-null OrderInfo.
      cell.setOrderInfo(new OrderInfo());
      layout.setCellBinding(0, 0, cell);

      CalcTableVSAssembly assembly = new CalcTableVSAssembly();
      assembly.setTableLayout(layout);
      assembly.setScriptTable(data);

      CalcTableLens calc = new CalcTableLens(data);
      calc.setElement(assembly);

      RuntimeCalcTableLens runtime = new RuntimeCalcTableLens(calc);

      XFormatInfo finfo = runtime.createXFormatInfo(0, 0);
      Assertions.assertNull(finfo);
   }

   @Test
   public void indexMapIsTheIdentityWithinItsSizeAndBeyondIt() {
      RuntimeCalcTableLens.IndexMap map = new RuntimeCalcTableLens.IndexMap(3);

      for(int i = 0; i < 3; i++) {
         Assertions.assertEquals(i, map.get(i));
      }

      Assertions.assertEquals(3, map.size());
      // an index past the size maps to itself
      Assertions.assertEquals(3, map.get(3));
      Assertions.assertEquals(5, map.get(5));
      Assertions.assertEquals(1, map.getReverse(1));
      // a value that no index maps to
      Assertions.assertEquals(-1, map.getReverse(9));
   }

   @Test
   public void rowAndColumnOfTheRuntimeTableAreTheOriginalOnesWithoutMapsAndWithIdentityMaps() {
      RuntimeCalcTableLens table = new RuntimeCalcTableLens(
         new CalcTableLens(XTableUtil.getDefaultTableLens()));

      for(int i = 0; i < 3; i++) {
         Assertions.assertEquals(i, table.getRow(i));
         Assertions.assertEquals(i, table.getCol(i));
      }

      table.setRowMap(new RuntimeCalcTableLens.IndexMap(3));
      table.setColMap(new RuntimeCalcTableLens.IndexMap(3));

      for(int i = 0; i < 3; i++) {
         Assertions.assertEquals(i, table.getRow(i));
         Assertions.assertEquals(i, table.getCol(i));
      }
   }

   @Test
   public void indexMapCloneKeepsTheMappingAndIsIndependentOfTheOriginal() {
      RuntimeCalcTableLens.IndexMap map = new RuntimeCalcTableLens.IndexMap(3);
      map.insert(0, 7, new CalcCellContext());
      RuntimeCalcTableLens.IndexMap copy = (RuntimeCalcTableLens.IndexMap) map.clone();

      Assertions.assertEquals(4, copy.size());
      Assertions.assertArrayEquals(new int[] { 7, 0, 1, 2 }, copy.getMapArray());
      Assertions.assertEquals(7, copy.get(0));
      Assertions.assertEquals(2, copy.get(3));

      copy.remove(0);
      Assertions.assertEquals(4, map.size());
      Assertions.assertArrayEquals(new int[] { 7, 0, 1, 2 }, map.getMapArray());
      Assertions.assertArrayEquals(new int[] { 0, 1, 2 }, copy.getMapArray());
   }

   @Test
   public void clonedRuntimeTableMapsItsRowsLikeTheOriginal() {
      RuntimeCalcTableLens table = new RuntimeCalcTableLens(
         new CalcTableLens(XTableUtil.getDefaultTableLens()));
      RuntimeCalcTableLens.IndexMap rowMap = new RuntimeCalcTableLens.IndexMap(3);
      rowMap.insert(0, 2, new CalcCellContext());
      table.setRowMap(rowMap);

      RuntimeCalcTableLens copy = table.clone();

      for(int i = 0; i < 4; i++) {
         Assertions.assertEquals(table.getRow(i), copy.getRow(i));
      }

      Assertions.assertEquals(2, copy.getRow(0));
   }

   private static RuntimeCalcTableLens.IndexMap mapWithAnInsertedRow() {
      RuntimeCalcTableLens.IndexMap map = new RuntimeCalcTableLens.IndexMap(3);
      map.insert(1, 0, new CalcCellContext());
      return map;
   }

   @Test
   public void indexMapInsertAndRemoveShiftTheLaterIndexes() {
      RuntimeCalcTableLens.IndexMap map = mapWithAnInsertedRow();

      Assertions.assertEquals(4, map.size());
      Assertions.assertArrayEquals(new int[] { 0, 0, 1, 2 }, map.getMapArray());
      // the first runtime row that shows layout row 0, and all of them
      Assertions.assertEquals(0, map.getReverse(0));
      Assertions.assertArrayEquals(new int[] { 0, 1 }, map.getReverseIndexs(0));

      map.remove(0);

      Assertions.assertEquals(3, map.size());
      Assertions.assertArrayEquals(new int[] { 0, 1, 2 }, map.getMapArray());
   }

   @Test
   public void indexMapReverseSearchWithAStartAndAnIncrementWalksBothWays() {
      RuntimeCalcTableLens.IndexMap map = mapWithAnInsertedRow();

      // the start index itself is searched too
      Assertions.assertEquals(0, map.getReverse(0, 0, 1), "forward from 0");
      Assertions.assertEquals(1, map.getReverse(0, 1, 1), "forward from 1");
      Assertions.assertEquals(1, map.getReverse(0, 3, -1), "backward from 3 finds the last match");
      Assertions.assertEquals(-1, map.getReverse(2, 0, -1), "nothing before the start");
      Assertions.assertEquals(-1, map.getReverse(0, 4, 1), "start past the end");
      Assertions.assertEquals(-1, map.getReverse(0, -1, 1), "negative start");
   }
}
