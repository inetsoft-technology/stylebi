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

package inetsoft.report.script.formula;

import inetsoft.report.LayoutTool;
import inetsoft.report.TableDataDescriptor;
import inetsoft.report.TableLens;
import inetsoft.report.filter.*;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.XTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
public class NamedCellRangeTest {

   @ParameterizedTest
   @CsvSource({
      "columnName, columnName",
      "columnName@group:value?condition, columnName",
      "columnName\\@group:value, columnName@group:value",
      "=expression, expression",
      "columnName@group:*, columnName" //test for*
   })
   void testNameCellRangeStructure(String input, String expectedColumn) {
      try {
         NamedCellRange range = new NamedCellRange(input);
         assertEquals(expectedColumn, range.getColumn());
      } catch (Exception e) {
         fail("Initialization failed: " + e.getMessage());
      }
   }

   @SuppressWarnings("unchecked")
   private static Map<String, NamedCellRange.GroupSpec> groupSpecs(NamedCellRange range)
      throws Exception
   {
      java.lang.reflect.Field field = NamedCellRange.class.getDeclaredField("groupspecs");
      field.setAccessible(true);
      return (Map<String, NamedCellRange.GroupSpec>) field.get(range);
   }

   private static boolean isSummary(NamedCellRange range) throws Exception {
      java.lang.reflect.Field field = NamedCellRange.class.getDeclaredField("summary");
      field.setAccessible(true);
      return field.getBoolean(range);
   }

   // Bug #82915: only a * typed in the range, quoted or not, is the wildcard for all groups. A
   // $cell reference, and the value it resolves to at run time, are never one, even if it is *.
   @Test
   void onlyAnAsteriskInTheRangeTextIsAWildcard() throws Exception {
      assertTrue(groupSpecs(new NamedCellRange("v@g:*")).get("g").isWildCard());
      assertTrue(groupSpecs(new NamedCellRange("v@g:'*'")).get("g").isWildCard());
      assertFalse(groupSpecs(new NamedCellRange("v@g:$g1")).get("g").isWildCard());
      assertFalse(groupSpecs(new NamedCellRange("v@g:East")).get("g").isWildCard());
      assertFalse(groupSpecs(new NamedCellRange("v@g:**")).get("g").isWildCard());

      NamedCellRange.GroupSpec resolved = new NamedCellRange.GroupSpec((Object) "*");
      assertEquals("*", resolved.getValue());
      assertTrue(resolved.isByValue());
      assertFalse(resolved.isWildCard());
      assertNotEquals(new NamedCellRange.GroupSpec("*"), resolved);
   }

   @Test
   void parsesSeveralGroupSpecsSeparatedBySemicolons() throws Exception {
      NamedCellRange range = new NamedCellRange("col@g1:v1;g2:v2");
      assertEquals("col", range.getColumn());
      assertEquals(Set.of("g1", "g2"), groupSpecs(range).keySet());
      assertEquals("v1", groupSpecs(range).get("g1").getValue());
      assertEquals("v2", groupSpecs(range).get("g2").getValue());
   }

   @Test
   void escapedSemicolonStaysInsideTheGroupValue() throws Exception {
      NamedCellRange range = new NamedCellRange("col@g:v1\\;v2");
      assertEquals(Set.of("g"), groupSpecs(range).keySet());
      assertEquals("v1;v2", groupSpecs(range).get("g").getValue());
   }

   @Test
   void questionMarkSplitsOffTheCondition() throws Exception {
      NamedCellRange range = new NamedCellRange("col@g:v?cond");
      assertEquals(Set.of("g"), groupSpecs(range).keySet());
      assertEquals("cond", range.getCondition());
   }

   @ParameterizedTest
   @ValueSource(strings = { "?", "@", "{", "}", ",", "=", ";", "&", "'" })
   void backslashEscapedSpecialCharacterStaysInTheColumnName(String special) throws Exception {
      NamedCellRange range = new NamedCellRange("a\\" + special + "b@g:1");
      assertEquals("a" + special + "b", range.getColumn());
   }

   @Test
   void escapedColonInTheGroupNameIsRestoredToAColon() throws Exception {
      NamedCellRange range = new NamedCellRange("col@a" + LayoutTool.SCRIPT_ESCAPED_COLON + "b:v");
      assertEquals(Set.of("a:b"), groupSpecs(range).keySet());
   }

   @Test
   void summaryAndExpressionFormsAreRecognized() throws Exception {
      NamedCellRange summary = new NamedCellRange("{sales}@g:v");
      assertTrue(isSummary(summary));
      assertFalse(summary.isExpression());
      assertEquals("sales", summary.getColumn());

      NamedCellRange expression = new NamedCellRange("=expr@g:v");
      assertTrue(expression.isExpression());
      assertFalse(isSummary(expression));
      assertEquals("expr", expression.getColumn());
   }

   @ParameterizedTest
   @ValueSource(strings = { "plain", "trailing\\", "a;b", "" })
   void decodeEscapedInvertsEncodeEscaped(String text) {
      assertEquals(text, NamedCellRange.decodeEscaped(NamedCellRange.encodeEscaped(text)));
   }

   @Test
   void testThrowExceptionWhenMissValue() {
      Exception exception = assertThrows(Exception.class, () -> {
         new NamedCellRange("columnName@group");
      });
      assertTrue(exception.getMessage().contains("Group value missing from range"));
   }

   /**
    * #75663: the base-table-reference flag defaults off and is settable, and drives
    * whether a by-name worksheet-table column read bypasses grouped/crosstab
    * summary routing in getCells.
    */
   @Test
   void testBaseTableReferenceFlag() throws Exception {
      NamedCellRange range = new NamedCellRange("col");
      assertFalse(range.isBaseTableReference());
      range.setBaseTableReference(true);
      assertTrue(range.isBaseTableReference());
   }

   /**
    * test when summary is true will  throw exception
    */
   @Test
   void testGetCellsWithSummaryTrue() throws Exception {
      NamedCellRange range = new NamedCellRange("{sales}@region:US?year>2020");

      Exception exception = assertThrows(Exception.class, () -> {
         range.getCells(mock(XTable.class), true);
      });

      assertTrue(exception.getMessage().contains("Summary reference is not supported in"));
   }

   /**
    * #75663: getCells must bypass the grouped/crosstab summary routing when the
    * range is a by-name worksheet-table reference (baseTableRef=true). This
    * reproduces the reported pollution structure: a top lens that still exposes
    * the table's flat detail columns but reports a CROSSTAB_TABLE descriptor and
    * nests a CrossTabFilter -- as when a crosstab-optimized freehand table pushes
    * aggregate info down into a shared base table. With the flag off, getCells
    * walks down to the nested crosstab and returns summary cells; with it on, it
    * reads the column's flat detail values instead.
    */
   @Test
   void testGetCellsBypassesNestedCrosstabForBaseTableReference() throws Exception {
      Object[][] data = {
         { "col1", "col2", "col3" },
         { "a", 1, 5.0 },
         { "a", 1, 5.0 }, // duplicate group (a,1) so the crosstab sum (10.0) differs from detail
         { "b", 3, 10.0 }
      };

      CrossTabFilter crosstab = new CrossTabFilter(
         new DefaultTableLens(data), new int[]{ 0 }, new int[]{ 1 }, new int[]{ 2 },
         new Formula[]{ new SumFormula() });
      // the crosstab genuinely reports a CROSSTAB_TABLE descriptor
      assertEquals(TableDataDescriptor.CROSSTAB_TABLE, crosstab.getDescriptor().getType());

      TableLens polluted = new PollutedCrosstabLens(new DefaultTableLens(data), crosstab);

      NamedCellRange range = new NamedCellRange("col3");

      // flag off (default): routed down to the nested crosstab -> summary cells
      Collection<?> summaryCells = range.getCells(polluted, false);

      // flag on: reads the flat detail column values, skipping the crosstab routing
      range.setBaseTableReference(true);
      Collection<?> flatCells = range.getCells(polluted, false);

      assertEquals(Arrays.asList(5.0, 5.0, 10.0), new ArrayList<>(flatCells));
      assertNotEquals(new ArrayList<>(flatCells), new ArrayList<>(summaryCells));
   }

   /**
    * Bug #78685: the grouped-table branch of getCells must also fail loud for a strict range
    * whose condition names an undefined column, and still filter on a valid condition.
    */
   @Test
   void testStrictConditionOnGroupedTable() throws Exception {
      Object[][] data = {
         { "col1", "col2", "col3" },
         { "a", 1, 5.0 },
         { "b", 3, 10.0 },
         { "c", 1, 2.5 }
      };
      TableLens grouped = new SummaryFilter(
         new DefaultTableLens(data), new int[] { 0 }, new int[] { 2 }, new SumFormula(), null);
      assertTrue(grouped instanceof GroupedTable);

      NamedCellRange bad = new NamedCellRange("col3?NOPE > 1");
      bad.setStrictMissing(true);
      Exception ex = assertThrows(Exception.class, () -> bad.getCells(grouped, false));
      assertTrue(ex.getMessage().contains("NOPE"), ex.getMessage());

      NamedCellRange good = new NamedCellRange("col3?col1 == 'b'");
      good.setStrictMissing(true);
      assertEquals(List.of(10.0), new ArrayList<>(good.getCells(grouped, false)));
   }

   /**
    * Test double for the crosstab-pollution structure: its own cell data is the
    * flat detail table (inherited from DefaultTableFilter), but it reports the
    * nested crosstab's descriptor and returns the crosstab from getTable() so
    * NamedCellRange.findSummaryTable can reach it.
    */
   private static final class PollutedCrosstabLens extends DefaultTableFilter {
      private final CrossTabFilter crosstab;

      PollutedCrosstabLens(TableLens detail, CrossTabFilter crosstab) {
         super(detail);
         this.crosstab = crosstab;
      }

      @Override
      public TableDataDescriptor getDescriptor() {
         return crosstab.getDescriptor();
      }

      @Override
      public TableLens getTable() {
         return crosstab;
      }
   }
}
