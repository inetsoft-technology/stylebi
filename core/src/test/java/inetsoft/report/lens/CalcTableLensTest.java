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

package inetsoft.report.lens;

import inetsoft.report.internal.table.RuntimeCalcTableLens;
import inetsoft.report.script.formula.CalcRef;
import inetsoft.test.*;
import inetsoft.uql.XTable;
import inetsoft.uql.viewsheet.CalcTableVSAssembly;
import inetsoft.util.script.graal.GraalJavaScriptEnv;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
public class CalcTableLensTest {
   @Test
   public void testSerialize() throws Exception {
      CalcTableLens originalTable = new CalcTableLens(XTableUtil.getDefaultTableLens());
      XTable deserializedTable = TestSerializeUtils.serializeAndDeserialize(originalTable);
      Assertions.assertEquals(CalcTableLens.class, deserializedTable.getClass());
   }

   /**
    * Bug #75595: a bare named-cell reference ($name) as a formula result must be
    * resolved to its referenced value so a live CalcRef never leaks into the
    * cached cell data (which later crashed JSON serialization of
    * LoadTableDataCommand and hung the table on "loading").
    */
   @Test
   public void testUnwrapTopLevelCalcRef() {
      CalcRef ref = mock(CalcRef.class);
      when(ref.unwrap()).thenReturn("value1");

      Assertions.assertEquals("value1", CalcTableLens.unwrapCalcRefs(ref));
   }

   /**
    * Bug #75595: a CalcRef nested inside an array result (e.g. [$a, $b]) must
    * also be resolved, since ScriptValueConverter.toHost unwraps each array
    * element back to its raw host object.
    */
   @Test
   public void testUnwrapCalcRefInArray() {
      CalcRef a = mock(CalcRef.class);
      CalcRef b = mock(CalcRef.class);
      when(a.unwrap()).thenReturn(1);
      when(b.unwrap()).thenReturn(2);

      Object result = CalcTableLens.unwrapCalcRefs(new Object[]{ a, "x", b });

      Assertions.assertArrayEquals(new Object[]{ 1, "x", 2 }, (Object[]) result);
   }

   /**
    * Bug #75595: CalcRefs nested in arrays-of-arrays must be resolved too.
    */
   @Test
   public void testUnwrapCalcRefInNestedArray() {
      CalcRef a = mock(CalcRef.class);
      when(a.unwrap()).thenReturn(1);

      Object result = CalcTableLens.unwrapCalcRefs(new Object[]{ new Object[]{ a }, "y" });

      Object[] outer = (Object[]) result;
      Assertions.assertArrayEquals(new Object[]{ 1 }, (Object[]) outer[0]);
      Assertions.assertEquals("y", outer[1]);
   }

   /**
    * Bug #75595: results with no CalcRef must be returned unchanged (no
    * regression for ordinary numeric/string/array formula results).
    */
   @Test
   public void testNonCalcRefResultUnchanged() {
      Assertions.assertEquals("plain", CalcTableLens.unwrapCalcRefs("plain"));
      Assertions.assertEquals(42.0, CalcTableLens.unwrapCalcRefs(42.0));
      Assertions.assertNull(CalcTableLens.unwrapCalcRefs(null));

      Object[] arr = { 1, "a", null };
      Assertions.assertArrayEquals(new Object[]{ 1, "a", null }, (Object[]) CalcTableLens.unwrapCalcRefs(arr));
   }

   /**
    * Bug #76665: a $name reference that repeats across an expand region
    * unrelated to the current cell's own expand cursor unwraps to an
    * ambiguous, multi-element Object[] (the whole, unfiltered set of
    * instances). Returning that raw array as a bare cell value previously
    * leaked it into the cached cell data (rendering as the array's default
    * toString(), e.g. "[Ljava.lang.Object;@<hash>"); it must throw instead.
    */
   @Test
   public void testUnwrapTopLevelCalcRefThrowsOnAmbiguousArray() {
      CalcRef ref = mock(CalcRef.class);
      when(ref.unwrap()).thenReturn(new Object[]{ 100.0, 200.0 });
      when(ref.getCellName()).thenReturn("AmtDetail");

      Assertions.assertThrows(inetsoft.util.script.ScriptException.class,
                              () -> CalcTableLens.unwrapCalcRefs(ref));
   }

   /**
    * A hand-typed formula cell (content:"formula") referencing a bare, unqualified
    * column name (e.g. Sum(PAID) instead of Sum(field['PAID'])) is invalid syntax in
    * the calc-table script scope and always throws a ReferenceError, regardless of
    * grouping. The rendered cell must lead with that ReferenceError and the
    * GraalJavaScriptEnv.getSuggestion() fix-it hint, not the generic "Assembly: <name>"
    * context label, since a cell only has room to render one line.
    */
   @Test
   public void testFormulaErrorSurfacesReferenceErrorAndHintFirst() {
      DefaultTableLens data = new DefaultTableLens(new Object[][] {
         { "id" },
         { 1 }
      });

      CalcTableVSAssembly assembly = new CalcTableVSAssembly();
      assembly.setScriptTable(data);
      assembly.setScriptEnv(new GraalJavaScriptEnv());

      CalcTableLens calc = new CalcTableLens(data);
      calc.setElement(assembly);
      calc.setFormula(1, 0, "Sum(PAID)");

      Object value = calc.getValue(1, 0);

      Assertions.assertTrue(value instanceof String, "expected an ERROR string, got: " + value);
      String message = (String) value;
      String firstLine = message.split("\n", 2)[0];
      Assertions.assertTrue(
         firstLine.contains("ReferenceError") && firstLine.contains("is not defined"),
         "first line should be the actual JS error, not the Assembly label: " + message);
      Assertions.assertTrue(message.contains("data['columnName']"),
         "message should include the getSuggestion() fix-it hint: " + message);
      Assertions.assertFalse(message.contains("referenced using field['columnName']"),
         "calc-table hint must not teach the silent-0 field['columnName'] form: " + message);
   }

   private RuntimeCalcTableLens boundGroupLens(String formula) {
      return groupLens("toList(data['id'])", formula);
   }

   private RuntimeCalcTableLens strictGroupLens(String formula) {
      CalcTableLens calc = sourceLens("toList(data['id'])", formula);
      calc.setStrictLookup(true);
      return calc.process0();
   }

   private RuntimeCalcTableLens groupLens(String groupFormula, String formula) {
      return sourceLens(groupFormula, formula).process0();
   }

   private CalcTableLens sourceLens(String groupFormula, String formula) {
      DefaultTableLens data = new DefaultTableLens(new Object[][] {
         { "id", "amt" },
         { 1, 10 },
         { 2, 20 },
         { 3, 30 }
      });

      CalcTableVSAssembly assembly = new CalcTableVSAssembly();
      assembly.setScriptTable(data);
      assembly.setScriptEnv(new GraalJavaScriptEnv());

      // column 0 is a bound-column style group (a plain list, no source row scope),
      // column 1 is the formula under test
      CalcTableLens calc = new CalcTableLens(2, 2);
      calc.setElement(assembly);
      calc.setFormula(1, 0, groupFormula);
      calc.setExpansion(1, 0, CalcTableLens.EXPAND_VERTICAL);
      calc.setFormula(1, 1, formula);
      return calc;
   }

   /**
    * Bug #85714: by default a lookup of a column the data does not have reads as blank, so a
    * saved dashboard does not turn into error cells.
    */
   @Test
   public void testMissingColumnReadsAsBlankByDefault() {
      String[] blank = {
         "sum(data[\"NOPE\"])", "data[\"amt@NOPE:b\"]", "sum(data[\"amt@NOPE:b\"])",
         "field[\"NOPE\"]" };

      for(String formula : blank) {
         Object value = boundGroupLens(formula).getObject(1, 1);
         Assertions.assertTrue(value == null || "".equals(value),
                               formula + " should be blank, got: " + value);
      }

      // a condition that cannot be evaluated does not filter
      Object total = boundGroupLens("sum(data[\"amt?NOPE > 1\"])").getObject(1, 1);
      Assertions.assertEquals(60.0, ((Number) total).doubleValue());
   }

   /**
    * Bug #85714: missing columns in the detail, subtotal and grand total cells of a grouped
    * table leave those cells blank and do not spread to the cells that sum them.
    */
   @Test
   public void testMissingColumnInGroupedTableWithSubtotals() {
      DefaultTableLens data = new DefaultTableLens(new Object[][] {
         { "region", "id", "amt" },
         { "East", 1, 10 }, { "East", 2, 20 }, { "West", 3, 30 } });
      CalcTableVSAssembly assembly = new CalcTableVSAssembly();
      assembly.setScriptTable(data);
      assembly.setScriptEnv(new GraalJavaScriptEnv());

      // row 1 is the detail, row 2 the region subtotal and row 3 the grand total
      CalcTableLens calc = new CalcTableLens(4, 4);
      calc.setElement(assembly);
      calc.setFormula(1, 0, "toList(data['region'])");
      calc.setCellName(1, 0, "region");
      calc.setExpansion(1, 0, CalcTableLens.EXPAND_VERTICAL);
      calc.setFormula(1, 1, "toList(data['id@region:$region'])");
      calc.setCellName(1, 1, "id");
      calc.setExpansion(1, 1, CalcTableLens.EXPAND_VERTICAL);
      calc.setRowGroup(1, 1, "region");
      calc.setFormula(1, 2, "sum(data['amt@id:$id'])");
      calc.setCellName(1, 2, "amt");
      calc.setRowGroup(1, 2, "id");
      calc.setFormula(1, 3, "sum(data['amt@v:$region'])");
      calc.setCellName(1, 3, "missing");
      calc.setRowGroup(1, 3, "id");
      calc.setFormula(2, 2, "sum($amt)");
      calc.setCellName(2, 2, "subtotal");
      calc.setRowGroup(2, 2, "region");
      calc.setFormula(2, 3, "sum($missing)");
      calc.setRowGroup(2, 3, "region");
      calc.setFormula(3, 2, "sum($subtotal)");
      calc.setFormula(3, 3, "sum(data['amt@NOPE:b'])");

      RuntimeCalcTableLens table = calc.process0();
      List<List<Object>> cells = new ArrayList<>();

      for(int r = 1; table.moreRows(r); r++) {
         cells.add(Arrays.asList(table.getObject(r, 2), table.getObject(r, 3)));
      }

      // East detail twice, East subtotal, West detail, West subtotal, grand total
      Assertions.assertEquals(
         Arrays.asList(Arrays.asList(10.0, null), Arrays.asList(20.0, null),
                       Arrays.asList(30.0, null), Arrays.asList(30.0, null),
                       Arrays.asList(30.0, null), Arrays.asList(60.0, null)),
         cells);
   }

   /**
    * Bug #85714: a strict copy of a lens reports the missing column of the formula that looks
    * it up, not of a cell that only reads the error, and leaves the source lens lenient.
    */
   @Test
   public void testStrictCopyReportsFormulaErrorAndLeavesSourceAlone() {
      String formula = "sum(data[\"amt@NOPE:b\"])";
      CalcTableLens source = sourceLens("toList(data['id'])", formula);
      RuntimeCalcTableLens before = source.process0();
      Assertions.assertNull(before.getFormulaError(formula));

      CalcTableLens copy = source.clone();
      copy.setStrictLookup(true);
      RuntimeCalcTableLens strict = copy.process0();
      Assertions.assertTrue(String.valueOf(strict.getObject(1, 1)).startsWith("ERROR"));
      Assertions.assertTrue(strict.getFormulaError(formula).contains("\"NOPE\" not found"));
      Assertions.assertNull(strict.getFormulaError("toList(data['id'])"));

      Assertions.assertFalse(source.isStrictLookup());
      Assertions.assertEquals(formula, source.getFormula(1, 1));
      Object after = source.process0().getObject(1, 1);
      Assertions.assertFalse(String.valueOf(after).startsWith("ERROR"), "got: " + after);
   }

   /**
    * Bug #76665 (mode 3): Sum(field["X"]) in a calc-table cell whose group is not a
    * rowList reads field as the calc table's own row. A column that is not in that
    * scope (nonexistent, or a real source column) previously read as undefined and
    * summed to a silent 0; every instance must now be a named error.
    */
   @Test
   public void testFieldMissColumnFailsLoudOnEveryInstance() {
      for(String col : new String[] { "NOPE", "amt" }) {
         RuntimeCalcTableLens calc = strictGroupLens("Sum(field[\"" + col + "\"])");
         Assertions.assertTrue(calc.getRowCount() >= 4, "rows: " + calc.getRowCount());

         for(int r = 1; r <= 3; r++) {
            Object value = calc.getObject(r, 1);
            Assertions.assertTrue(value instanceof String && ((String) value).startsWith("ERROR"),
               "row " + r + " col " + col + " should be an error, got: " + value);
            Assertions.assertTrue(((String) value).contains("\"" + col + "\" not found"),
               "error should name the column: " + value);
            Assertions.assertTrue(((String) value).contains("rowList"),
               "error should explain field scope: " + value);
         }
      }
   }

   /**
    * String coercion of the strict field probes valueOf/toString/join; it must not
    * throw, so only a real column read is an error.
    */
   @Test
   public void testStrictFieldStringCoercionDoesNotThrow() {
      for(String f : new String[] { "'' + field", "String(field)", "`${field}`" }) {
         RuntimeCalcTableLens calc = strictGroupLens(f);
         Object value = calc.getObject(1, 1);
         Assertions.assertFalse(value instanceof String && ((String) value).startsWith("ERROR"),
            f + " should not error, got: " + value);
      }
   }

   /**
    * rowList-driven groups install a source-row field scope that is not strict and
    * must keep resolving columns.
    */
   @Test
   public void testRowListFieldStillResolves() {
      RuntimeCalcTableLens calc = groupLens("rowList(data, 'id')", "field[\"amt\"]");
      Object value = calc.getObject(1, 1);
      Assertions.assertEquals(10.0, ((Number) value).doubleValue(), "got: " + value);
   }

   /**
    * Bug #78599: sum(data["NOPE"]) in a calc-table cell must be a named error on every
    * instance, while a real column still computes.
    */
   @Test
   public void testDataMissColumnFailsLoud() {
      RuntimeCalcTableLens calc = strictGroupLens("sum(data[\"NOPE\"])");

      for(int r = 1; r <= 3; r++) {
         Object value = calc.getObject(r, 1);
         Assertions.assertTrue(value instanceof String && ((String) value).startsWith("ERROR"),
            "row " + r + " should be an error, got: " + value);
         Assertions.assertTrue(((String) value).contains("\"NOPE\" not found"),
            "error should name the column: " + value);
      }

      calc = strictGroupLens("sum(data[\"amt\"])");
      Assertions.assertEquals(60.0, ((Number) calc.getObject(1, 1)).doubleValue());
   }

   /**
    * Bug #78685: a condition of data["amt?cond"] that names something undefined must be a
    * named error on every instance, not the unfiltered total; resolvable conditions keep
    * filtering.
    */
   @Test
   public void testDataMissConditionNameFailsLoud() {
      for(String cond : new String[] { "NOPE > 1", "id == NOPE", "field['NOPE'] > 1" }) {
         RuntimeCalcTableLens calc = strictGroupLens("sum(data[\"amt?" + cond + "\"])");

         for(int r = 1; r <= 3; r++) {
            Object value = calc.getObject(r, 1);
            Assertions.assertTrue(value instanceof String && ((String) value).startsWith("ERROR"),
               cond + " row " + r + " should be an error, got: " + value);
            Assertions.assertTrue(((String) value).contains("NOPE\" not found"),
               "error should name NOPE: " + value);
         }
      }

      String[][] controls = {
         { "amt?id > 1", "50.0" }, { "amt?Math.abs(id) > 1", "50.0" },
         { "amt?parseInt('1') == 1", "60.0" }, { "amt?typeof NOPE == 'undefined'", "60.0" } };

      for(String[] control : controls) {
         RuntimeCalcTableLens calc = strictGroupLens("sum(data[\"" + control[0] + "\"])");
         Assertions.assertEquals(Double.parseDouble(control[1]),
            ((Number) calc.getObject(1, 1)).doubleValue(), control[0]);
      }
   }
}
