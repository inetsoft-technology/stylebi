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

import inetsoft.report.*;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static inetsoft.report.composition.execution.CrosstabVSAQuerySupport.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  DcInMemoryViewsheetFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSFormatTableLensCrosstabAlignTest {
   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();
   private DcInMemoryViewsheetFixture.RuntimeSheet sheet;

   @BeforeEach
   void setUp() throws Exception {
      fixture.setUp();
      sheet = fixture.openRuntime(NAMES, TYPES, salesRows());
   }

   @AfterEach
   void tearDown() {
      fixture.tearDown();
   }

   private static final int H = StyleConstants.H_LEFT | StyleConstants.H_CENTER |
      StyleConstants.H_RIGHT;

   @Test
   void columnHeadersTakeTheDataEdgeAndLabelsGoLeft() throws Exception {
      VSFormatTableLens lens = lens("C1", VizMark.MODERN_LIGHT, null, null,
                                    new VSDimensionRef[] { dim("Region") },
                                    new VSDimensionRef[] { dim("Product") },
                                    agg("Qty", AggregateFormula.SUM));

      // dimension values and the total above the numbers
      assertEquals(StyleConstants.H_RIGHT, lens.getAlignment(0, 1) & H);
      assertEquals(StyleConstants.H_RIGHT, lens.getAlignment(0, 4) & H);
      // row labels, the grand total label and the corner
      assertEquals(StyleConstants.H_LEFT, lens.getAlignment(1, 0) & H);
      assertEquals(StyleConstants.H_LEFT, lens.getAlignment(3, 0) & H);
      assertEquals(StyleConstants.H_LEFT, lens.getAlignment(0, 0) & H);
   }

   @Test
   void aMeasureHeaderOverTheNumbersIsRight() throws Exception {
      VSFormatTableLens lens = lens("C2", VizMark.MODERN_LIGHT, null, null,
                                    new VSDimensionRef[] { dim("Region") },
                                    new VSDimensionRef[0], agg("Qty", AggregateFormula.SUM));

      assertEquals(StyleConstants.H_RIGHT, lens.getAlignment(0, 1) & H);
      assertEquals(StyleConstants.H_RIGHT, lens.getAlignment(0, 2) & H);
   }

   @Test
   void aMeasureLabelBesideTheRowLabelsIsLeft() throws Exception {
      VSFormatTableLens lens = lens("C3", VizMark.MODERN_LIGHT, null, null,
                                    new VSDimensionRef[] { dim("Region") },
                                    new VSDimensionRef[] { dim("Product") },
                                    agg("Qty", AggregateFormula.SUM),
                                    agg("Price", AggregateFormula.SUM));

      assertEquals(StyleConstants.H_LEFT, lens.getAlignment(1, 1) & H);
      assertEquals(StyleConstants.H_LEFT, lens.getAlignment(1, 0) & H);
   }

   @Test
   void aClassicCrosstabIsNotMoved() throws Exception {
      VSFormatTableLens lens = lens("C4", null, null, null,
                                    new VSDimensionRef[] { dim("Region") },
                                    new VSDimensionRef[] { dim("Product") },
                                    agg("Qty", AggregateFormula.SUM));

      assertEquals(StyleConstants.H_CENTER, lens.getAlignment(0, 1) & H);
      assertEquals(StyleConstants.H_CENTER, lens.getAlignment(1, 0) & H);
   }

   @Test
   void anotherTableStyleIsKept() throws Exception {
      VSFormatTableLens lens = lens("C5", VizMark.MODERN_LIGHT, "Some Other Style", null,
                                    new VSDimensionRef[] { dim("Region") },
                                    new VSDimensionRef[] { dim("Product") },
                                    agg("Qty", AggregateFormula.SUM));

      assertEquals(StyleConstants.H_CENTER, lens.getAlignment(0, 1) & H);
   }

   @Test
   void authorAlignmentWins() throws Exception {
      VSFormatTableLens lens = lens("C6", VizMark.MODERN_LIGHT, null, StyleConstants.H_CENTER,
                                    new VSDimensionRef[] { dim("Region") },
                                    new VSDimensionRef[] { dim("Product") },
                                    agg("Qty", AggregateFormula.SUM));

      // the author centered the row labels
      assertEquals(StyleConstants.H_CENTER, lens.getAlignment(1, 0) & H);
      assertEquals(StyleConstants.H_RIGHT, lens.getAlignment(0, 1) & H);
   }

   private VSFormatTableLens lens(String name, VizMark mark, String style, Integer rowLabelAlign,
                                  VSDimensionRef[] rows, VSDimensionRef[] cols,
                                  VSAggregateRef... aggs) throws Exception
   {
      CrosstabVSAssembly x = add(sheet, name, rows, cols, aggs);
      x.getVSAssemblyInfo().setVizMark(mark);
      // a new crosstab carries the default style, which leaves the headers centered
      x.setTableStyleValue(style == null ? TableDataVSAssemblyInfo.DEFAULT_STYLE : style);
      TableLens data = data(sheet, name);

      if(rowLabelAlign != null) {
         VSCompositeFormat vfmt = new VSCompositeFormat();
         vfmt.getUserDefinedFormat().setAlignmentValue(rowLabelAlign);
         x.getFormatInfo().setFormat(data.getDescriptor().getCellDataPath(1, 0), vfmt);
      }

      return new VSFormatTableLens(sheet.box(), name, data, false);
   }
}
