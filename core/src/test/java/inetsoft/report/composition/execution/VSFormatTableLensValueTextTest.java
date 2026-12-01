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
package inetsoft.report.composition.execution;

import inetsoft.report.*;
import inetsoft.report.internal.table.PresenterRef;
import inetsoft.report.internal.table.RuntimeCalcTableLens;
import inetsoft.report.lens.CalcTableLens;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.report.painter.BarPresenter;
import inetsoft.report.painter.IconCounterPresenter;
import inetsoft.report.painter.PresenterPainter;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.script.graal.GraalJavaScriptEnv;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82517: a Bar or Stars cell with a negative or NaN value shows its text only on a modern
 * table (one with a vizMark). A classic table, which has no vizMark, draws nothing there as it
 * always did. The value is read through getObject, the way the table image and the exports do.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class, LibManagerTestConfiguration.class, PluginsTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSFormatTableLensValueTextTest {
   private static final String BAR = "inetsoft.report.painter.BarPresenter";
   private static final String STARS = "inetsoft.report.painter.IconCounterPresenter";

   @BeforeEach
   void setUp() {
      env = new GraalJavaScriptEnv();
      env.init();
   }

   @Test
   void aClassicBarCellWithANegativeValueHasNoText() throws Exception {
      assertNull(barText(lens(BAR, null, "-35")));
   }

   @Test
   void aClassicBarCellWithNaNHasNoText() throws Exception {
      assertNull(barText(lens(BAR, null, "NaN")));
   }

   @Test
   void aModernBarCellWithANegativeValueHasItsText() throws Exception {
      assertEquals("-35.0", barText(lens(BAR, VizMark.MODERN_LIGHT, "-35")));
      assertEquals("-35.0", barText(lens(BAR, VizMark.MODERN_DARK, "-35")));
   }

   @Test
   void aModernBarCellWithNaNHasItsText() throws Exception {
      assertEquals("NaN", barText(lens(BAR, VizMark.MODERN_LIGHT, "NaN")));
   }

   @Test
   void aPositiveBarCellHasNoTextClassicOrModern() throws Exception {
      assertNull(barText(lens(BAR, null, "5")));
      assertNull(barText(lens(BAR, VizMark.MODERN_LIGHT, "5")));
   }

   @Test
   void aClassicStarsCellWithANegativeValueHasNoTextAndIsNotFilled() throws Exception {
      IconCounterPresenter stars = starsOf(lens(STARS, null, "-35"));

      assertNull(stars.valueText());
      assertFalse(stars.isFill());
   }

   @Test
   void aClassicStarsCellWithNaNHasNoText() throws Exception {
      assertNull(starsOf(lens(STARS, null, "NaN")).valueText());
   }

   @Test
   void aModernStarsCellWithANegativeValueHasItsText() throws Exception {
      IconCounterPresenter stars = starsOf(lens(STARS, VizMark.MODERN_LIGHT, "-35"));

      assertEquals("-35.0", stars.valueText());
      assertTrue(stars.isFill());
   }

   @Test
   void aPositiveStarsCellHasNoTextClassicOrModern() throws Exception {
      assertNull(starsOf(lens(STARS, null, "5")).valueText());
      assertNull(starsOf(lens(STARS, VizMark.MODERN_LIGHT, "5")).valueText());
   }

   @Test
   void aMarkSetAfterTheLensWasBuiltTakesEffect() throws Exception {
      VSFormatTableLens lens = lens(BAR, null, "-35");
      assertNull(barText(lens));

      lastAssembly.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);

      assertEquals("-35.0", barText(lens));
   }

   private static String barText(VSFormatTableLens lens) {
      Object cell = lens.getObject(1, 1);
      assertInstanceOf(PresenterPainter.class, cell, "the cell must reach the presenter branch");
      return ((BarPresenter) ((PresenterPainter) cell).getPresenter()).valueText();
   }

   private static IconCounterPresenter starsOf(VSFormatTableLens lens) {
      Object cell = lens.getObject(1, 1);
      assertInstanceOf(PresenterPainter.class, cell, "the cell must reach the presenter branch");
      return (IconCounterPresenter) ((PresenterPainter) cell).getPresenter();
   }

   // a calc table whose cell (1, 1) is the formula, shown with the presenter
   private VSFormatTableLens lens(String presenter, VizMark mark, String formula) {
      Viewsheet vs = new Viewsheet();
      CalcTableVSAssembly assembly = new CalcTableVSAssembly(vs, "Calc1");
      lastAssembly = assembly;
      assembly.getVSAssemblyInfo().setVizMark(mark);
      TableLayout layout = assembly.getTableLayout();
      layout.setColCount(2);

      for(int r = 0; r < 2; r++) {
         for(int c = 0; c < 2; c++) {
            layout.setCellBinding(r, c, new TableCellBinding(
               r == 0 ? CellBinding.BIND_TEXT : CellBinding.BIND_FORMULA, "x"));
         }
      }

      FormulaTable elem = mock(FormulaTable.class);
      when(elem.getScriptEnv()).thenReturn(env);
      when(elem.getTableLayout()).thenReturn(layout);
      when(elem.getID()).thenReturn("Calc1");
      when(elem.getScriptTable()).thenReturn(new DefaultTableLens(new Object[][] {
         { "name", "value" }, { "a", 1 } }));

      CalcTableLens calc = new CalcTableLens(2, 2);
      calc.setElement(elem);
      calc.setObject(0, 0, "n");
      calc.setObject(0, 1, "v");
      calc.setObject(1, 0, new CalcTableLens.Formula("1"));
      // a formula cannot return NaN (the script result comes back empty), so NaN is a plain value
      calc.setObject(1, 1, "NaN".equals(formula) ? (Object) Double.NaN
         : new CalcTableLens.Formula(formula));
      RuntimeCalcTableLens runtime = calc.process();

      VSCompositeFormat vfmt = new VSCompositeFormat();
      vfmt.getUserDefinedFormat().setPresenterValue(new PresenterRef(presenter));
      TableDataPath path =
         ((CalcTableVSAssemblyInfo) assembly.getVSAssemblyInfo()).getCellDataPath(1, 1);
      assembly.getFormatInfo().setFormat(path, vfmt);
      vs.addAssembly(assembly);

      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "ValueText", null);
      ViewsheetSandbox box = new ViewsheetSandbox(
         vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      return new VSFormatTableLens(box, "Calc1", runtime, true);
   }

   private GraalJavaScriptEnv env;
   private CalcTableVSAssembly lastAssembly;
}
