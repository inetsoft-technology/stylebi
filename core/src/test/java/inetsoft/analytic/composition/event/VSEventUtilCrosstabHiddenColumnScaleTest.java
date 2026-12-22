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
package inetsoft.analytic.composition.event;

import inetsoft.report.TableDataDescriptor;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.CrosstabVSAssemblyInfo;
import inetsoft.uql.VariableTable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Point2D;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bug #84929: with Scale to Screen, the runtime width of a hidden crosstab column was stored
 * as 0 (CrosstabVSAssemblyInfo.getColumnWidth2 returns 0 for a hidden column), so the column
 * stayed at width 0 after Show Columns.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSEventUtilCrosstabHiddenColumnScaleTest {
   @Test
   void hiddenColumnIsNotStoredAsZeroAndRestoresAfterShow() throws Exception {
      Fixture f = createFixture();
      f.info.addHiddenColumn(1, f.lens);
      assertTrue(f.info.isColumnHidden(1, f.lens));

      applyScale(f);

      f.info.clearHiddenColumns();
      assertTrue(f.info.getColumnWidth2(1, f.lens) > 0,
                 "a column hidden while scaling must not keep width 0 after it is shown");
      assertEquals(COL_WIDTH, f.info.getColumnWidth2(1, f.lens), 0.0001,
                   "the column falls back to its design width");
   }

   @Test
   void lastVisibleColumnFillsTableWhenLastColumnIsHidden() throws Exception {
      Fixture f = createFixture();
      f.info.addHiddenColumn(2, f.lens);

      applyScale(f);

      double tableWidth = Math.floor(TABLE_WIDTH * RATIO_X);
      double w0 = f.info.getColumnWidth(0);
      double w1 = f.info.getColumnWidth(1);
      assertTrue(w0 > 0);
      assertEquals(tableWidth, w0 + w1, 0.0001,
                   "the last visible column fills the remaining width");

      f.info.clearHiddenColumns();
      assertTrue(f.info.getColumnWidth2(2, f.lens) > 0);
   }

   @Test
   void lastColumnStillFillsTableWhenNothingHidden() throws Exception {
      Fixture f = createFixture();

      applyScale(f);

      double tableWidth = Math.floor(TABLE_WIDTH * RATIO_X);
      double total = f.info.getColumnWidth(0) + f.info.getColumnWidth(1) +
         f.info.getColumnWidth(2);
      assertEquals(tableWidth, total, 0.0001);
   }

   private void applyScale(Fixture f) throws Exception {
      ViewsheetSandbox box = Mockito.mock(ViewsheetSandbox.class);
      Mockito.when(box.getVariableTable()).thenReturn(new VariableTable());
      Mockito.when(box.getSandboxes()).thenReturn(new ViewsheetSandbox[0]);
      Mockito.when(box.getVSTableLens("Crosstab1", false)).thenReturn(f.lens);
      VSEventUtil.applyScale(f.vs, new Point2D.Double(RATIO_X, 1.0), true, null, 375, 667, box);
   }

   private Fixture createFixture() {
      Fixture f = new Fixture();
      f.vs = new Viewsheet();
      f.vs.getViewsheetInfo().setScaleToScreen(true);

      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(f.vs, "Crosstab1");
      crosstab.setPixelOffset(new Point(0, 0));
      crosstab.setPixelSize(new Dimension(TABLE_WIDTH, 200));
      f.vs.addAssembly(crosstab);
      f.info = (CrosstabVSAssemblyInfo) crosstab.getInfo();

      for(int i = 0; i < 3; i++) {
         f.info.setColumnWidthValue(i, COL_WIDTH);
      }

      TableDataDescriptor desc = Mockito.mock(TableDataDescriptor.class);
      f.lens = Mockito.mock(VSTableLens.class);
      Mockito.when(f.lens.getDescriptor()).thenReturn(desc);
      Mockito.when(f.lens.getColCount()).thenReturn(3);
      Mockito.when(f.lens.getHeaderRowCount()).thenReturn(1);
      Mockito.when(f.lens.moreRows(Mockito.anyInt())).thenAnswer(a -> (int) a.getArgument(0) < 2);

      for(int i = 0; i < 3; i++) {
         Mockito.when(desc.getColDataPath(i)).thenReturn(new TableDataPath("c" + i));
         Mockito.when(f.lens.getObject(0, i)).thenReturn("c" + i);
      }

      return f;
   }

   private static class Fixture {
      Viewsheet vs;
      CrosstabVSAssemblyInfo info;
      VSTableLens lens;
   }

   private static final int TABLE_WIDTH = 300;
   private static final double RATIO_X = 2.0;
   private static final double COL_WIDTH = 100;
}
