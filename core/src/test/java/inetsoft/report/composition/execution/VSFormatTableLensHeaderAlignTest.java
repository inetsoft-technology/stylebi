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
package inetsoft.report.composition.execution;

import inetsoft.report.StyleConstants;
import inetsoft.report.TableDataPath;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A modern table header takes the horizontal alignment of the data under it; the author's
 * alignment and a classic table are kept.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSFormatTableLensHeaderAlignTest {
   private static final int H = StyleConstants.H_LEFT | StyleConstants.H_CENTER |
      StyleConstants.H_RIGHT;

   @Test
   void modernNumericHeaderIsRightAndTextHeaderIsLeft() {
      VSFormatTableLens lens = lens(VizMark.MODERN_LIGHT, null);

      assertEquals(StyleConstants.H_RIGHT, lens.getAlignment(0, 1) & H);
      assertEquals(StyleConstants.H_LEFT, lens.getAlignment(0, 0) & H);
   }

   @Test
   void classicHeaderIsNotMoved() {
      VSFormatTableLens classic = lens(null, null);

      // a classic table keeps the base lens alignment for the header
      assertEquals(classic.getTable().getAlignment(0, 1) & H, classic.getAlignment(0, 1) & H);
   }

   @Test
   void authorAlignmentWins() {
      VSFormatTableLens lens = lens(VizMark.MODERN_LIGHT, StyleConstants.H_CENTER);

      assertEquals(StyleConstants.H_CENTER, lens.getAlignment(0, 1) & H);
   }

   @Test
   void freehandTableIsNotMoved() {
      assertEquals(freehand(null).getAlignment(0, 1), freehand(VizMark.MODERN_LIGHT).getAlignment(0, 1));
      assertEquals(freehand(null).getAlignment(0, 0), freehand(VizMark.MODERN_LIGHT).getAlignment(0, 0));
   }

   private VSFormatTableLens freehand(VizMark mark) {
      Viewsheet vs = new Viewsheet();
      CalcTableVSAssembly assembly = new CalcTableVSAssembly(vs, "calc1");
      assembly.getVSAssemblyInfo().setVizMark(mark);
      DefaultTableLens base = new DefaultTableLens(new Object[][] {
         { "NAME", "QTY" }, { "a", 1 }, { "b", 22 } });
      base.setHeaderRowCount(1);
      vs.addAssembly(assembly);
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "Freehand", null);
      ViewsheetSandbox box = new ViewsheetSandbox(
         vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      return new VSFormatTableLens(box, "calc1", base, false);
   }

   private VSFormatTableLens lens(VizMark mark, Integer headerAlign) {
      Viewsheet vs = new Viewsheet();
      TableVSAssembly assembly = new TableVSAssembly(vs, "table1");
      assembly.getVSAssemblyInfo().setVizMark(mark);
      // every new table carries the default style, which is what leaves the header centered
      assembly.setTableStyleValue(TableDataVSAssemblyInfo.DEFAULT_STYLE);
      DefaultTableLens base = new DefaultTableLens(new Object[][] {
         { "NAME", "QTY" }, { "a", 1 }, { "b", 22 } });
      base.setHeaderRowCount(1);

      if(headerAlign != null) {
         VSCompositeFormat vfmt = new VSCompositeFormat();
         vfmt.getUserDefinedFormat().setAlignmentValue(headerAlign);
         TableDataPath path = new TableDataPath(-1, TableDataPath.HEADER, "integer",
                                                new String[] { "QTY" });
         assembly.getFormatInfo().setFormat(path, vfmt);
      }

      vs.addAssembly(assembly);
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "HeaderAlign", null);
      ViewsheetSandbox box = new ViewsheetSandbox(
         vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      return new VSFormatTableLens(box, "table1", base, false);
   }
}
