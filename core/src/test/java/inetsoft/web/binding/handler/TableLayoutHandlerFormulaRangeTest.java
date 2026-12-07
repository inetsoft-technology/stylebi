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

package inetsoft.web.binding.handler;

import inetsoft.report.*;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.CalcTableVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.CalcTableVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Rectangle;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83137: a freehand table formula cell that is moved by insert row/column, copy-paste
 * or drag-drop had its positional cell range ('[2,1]:[5,3]') rewritten from uninitialized
 * bounds, collapsing it to '[rdiff,cdiff]:[rdiff,cdiff]' (losing '*', relative rows and the
 * row part of named-column ranges).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TableLayoutHandlerFormulaRangeTest {
   private static CalcTableVSAssemblyInfo build(int row, int col, String formula) {
      Viewsheet vs = new Viewsheet();
      CalcTableVSAssembly calc = new CalcTableVSAssembly(vs, "Calc1");
      vs.addAssembly(calc);
      CalcTableVSAssemblyInfo info = (CalcTableVSAssemblyInfo) calc.getInfo();
      TableLayout layout = calc.getTableLayout();
      layout.setColCount(5);

      while(layout.getRowCount() < 8) {
         layout.insertRow(1);
      }

      assertEquals(TableLayout.CALC, layout.getMode());
      layout.setCellBinding(row, col, new TableCellBinding(CellBinding.BIND_FORMULA, formula));
      return info;
   }

   private static String formula(CalcTableVSAssemblyInfo info, int row, int col) {
      CellBinding binding = info.getTableLayout().getCellBinding(row, col);
      assertNotNull(binding, "binding [" + row + "," + col + "]");
      assertEquals(CellBinding.BIND_FORMULA, binding.getType());
      return binding.getValue();
   }

   private static void op(CalcTableVSAssemblyInfo info, String op, int row, int col) {
      new TableLayoutHandler().doOperation(info, op, new Rectangle(col, row, 1, 1), 1);
   }

   @Test
   void copyPasteShiftsAbsoluteRangeWithTheCell() {
      CalcTableVSAssemblyInfo info = build(6, 1, "sum('[2,1]:[5,3]')");
      new TableLayoutHandler().copyOperation(info, "copy", new Rectangle(1, 6, 1, 1),
                                             new Rectangle(2, 7, 1, 1));

      assertEquals("sum('[2,1]:[5,3]')", formula(info, 6, 1));
      assertEquals("sum('[3,2]:[6,4]')", formula(info, 7, 2));
   }

   @Test
   void dragDropKeepsStarAndNamedColumnRange() {
      CalcTableVSAssemblyInfo info =
         build(6, 1, "sum('[2,1]:[*,3]') + sum('[2,state]:[5,state]')");
      new TableLayoutHandler().dropCell(info, new Rectangle(1, 6, 1, 1),
                                        new Rectangle(2, 7, 1, 1), true);

      assertEquals("sum('[3,2]:[*,4]') + sum('[3,state]:[6,state]')", formula(info, 7, 2));
   }

   @Test
   void insertRowKeepsRelativeRangeAndColumns() {
      CalcTableVSAssemblyInfo info =
         build(6, 1, "sum('[-4,1]:[-1,3]') + sum('[2,1]:[*,3]')");
      op(info, "insertRow", 3, 0);

      String moved = formula(info, 7, 1);
      // relative rows move with the formula cell; the column bounds and * must survive
      assertTrue(moved.startsWith("sum('[-4,1]:[-1,3]') + sum('["), moved);
      assertTrue(moved.matches(".*sum\\('\\[\\d+,1]:\\[\\*,3]'\\)$"), moved);
   }

   @Test
   void insertColKeepsRowsAndNamedColumnRange() {
      CalcTableVSAssemblyInfo info =
         build(6, 1, "sum('[2,1]:[5,3]') + sum('[2,state]:[5,state]')");
      op(info, "insertCol", 0, 0);

      String moved = formula(info, 6, 2);
      // a column insert must not touch the rows, nor a named column
      assertTrue(moved.matches("sum\\('\\[2,\\d+]:\\[5,\\d+]'\\) \\+ sum\\('\\[2,state]:\\[5,state]'\\)"),
                 moved);
   }
}
