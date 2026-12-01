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

import inetsoft.report.TableDataDescriptor;
import inetsoft.report.TableDataPath;
import inetsoft.report.filter.CrossFilter;
import inetsoft.test.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Point;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
public class CrosstabGroupSelectorTest {
   private CrossFilter mockCrossFilter;
   private Map<String, NamedCellRange.GroupSpec> groupSpecs;

   @BeforeEach
   void setUp() {
      mockCrossFilter = mock(CrossFilter.class);
      groupSpecs = new HashMap<>();
   }

   @Test
   void testGetSelectorWithGroupSpec() {
      // Mock group spec
      setupGroupSpec("group1", "groupValue", true);
      // Mock CrossFilter behavior
      mockCrossFilterBehavior(3, Map.of("group1", "groupValue"));
      // Mock wildcard group spec
      setupWildcardGroupSpec("group2");
      // mock header row
      mockHeaderRow("col1");

      CrosstabGroupSelector selector = CrosstabGroupSelector.getSelector(
         "col1", mockCrossFilter, groupSpecs);

      assertNotNull(selector);
      assertEquals(6, selector.getGroupCells().size());
   }

   /**
    * test getSelector with null group spec and value
    */
   @Test
   void testGetSelectorWithNullGroup() {
      // Mock null group spec
      setupGroupSpec("group1", null, true);
      // Mock null value
      Map<Object, Object> keyValuePairs = new HashMap<>();
      keyValuePairs.put("group1", null);
      mockCrossFilterBehavior(2, keyValuePairs);

      CrosstabGroupSelector selector = CrosstabGroupSelector.getSelector(
         "col1", mockCrossFilter, groupSpecs);

      assertNotNull(selector);
   }

   /**
    * Test that the init method throws an exception when the group spec is not found.
    */
   @Test
   void testInitThrownException() {
      setupGroupSpec("group11", "value1", false);

      RuntimeException exception = assertThrows(RuntimeException.class, () -> {
         CrosstabGroupSelector.getSelector("col1", mockCrossFilter, groupSpecs);
      });

      assertTrue(exception.getMessage().contains("Group positional reference not allowed in table reference"));
   }

   /**
    * test match with null， total cell，check not at the deep enough level
    */
   @Test
   void testMatchWithNullandTotalCell() {
      setupGroupSpec("group1", "groupValue", true);
      mockCrossFilterBehavior(3, Map.of("group1", "groupValue"));
      mockHeaderRow("col1");

      CrosstabGroupSelector selector = CrosstabGroupSelector.getSelector(
         "col1", mockCrossFilter, groupSpecs);
      TableDataDescriptor mockTableDataDescriptor = mock(TableDataDescriptor.class);

      //check when unknown cell, tpath = null
      when(mockTableDataDescriptor.getCellDataPath(anyInt(), anyInt())).thenReturn(null);
      when(mockCrossFilter.getDescriptor()).thenReturn(mockTableDataDescriptor);
      assertEquals(RangeProcessor.NO, selector.match(mockCrossFilter, 0, 0));

      //check ignore 'Total' header cell
      when(mockCrossFilter.getDescriptor()).thenReturn(mockTableDataDescriptor);
      when(mockTableDataDescriptor.getCellDataPath(anyInt(),anyInt())).thenReturn(new TableDataPath());
      assertEquals(RangeProcessor.NO, selector.match(mockCrossFilter, 0, 0));

      //check not at the deep enough level
      TableDataPath mockTPath = mock(TableDataPath.class);
      when(mockTPath.getType()).thenReturn(TableDataPath.GROUP_HEADER);
      when(mockTPath.getPath()).thenReturn(new String[]{"col1"});
      when(mockTableDataDescriptor.getCellDataPath(anyInt(), anyInt())).thenReturn(mockTPath);
      assertEquals(RangeProcessor.NO, selector.match(mockCrossFilter, 0, 0));
   }

   @Test
   void testMatchWithWrongAggregateColumn() {
      // Mock CrossCalcFilter behavior
      mockCrossFilterBehavior(3, Map.of("group1", "groupValue"));

      mockHeaderRow("col1");

      CrosstabGroupSelector selector = CrosstabGroupSelector.getSelector(
         "col1", mockCrossFilter, groupSpecs);

      TableDataDescriptor mockTableDataDescriptor = mock(TableDataDescriptor.class);
      when(mockCrossFilter.getDescriptor()).thenReturn(mockTableDataDescriptor);

      TableDataPath mockTPath = mock(TableDataPath.class);
      when(mockTPath.getType()).thenReturn(TableDataPath.GROUP_HEADER);
      when(mockTPath.getPath()).thenReturn(new String[]{"col0"});
      when(mockTableDataDescriptor.getCellDataPath(anyInt(), anyInt())).thenReturn(mockTPath);

      assertEquals(RangeProcessor.NO, selector.match(mockCrossFilter, 0, 0));
   }

   @Test
   void testMatchWithValidPath() {
      setupGroupSpec("group1", "groupValue", true);
      mockCrossFilterBehavior(3, Map.of("group1", "groupValue"));
      mockHeaderRow("col1");

      CrosstabGroupSelector selector = CrosstabGroupSelector.getSelector(
         "col1", mockCrossFilter, groupSpecs);

      TableDataDescriptor mockTableDataDescriptor = mock(TableDataDescriptor.class);
      when(mockCrossFilter.getDescriptor()).thenReturn(mockTableDataDescriptor);

      TableDataPath mockTPath = mock(TableDataPath.class);

      //check col in groups
      when(mockTPath.getType()).thenReturn(TableDataPath.GROUP_HEADER);
      when(mockTPath.getPath()).thenReturn(new String[]{"group1", "col1"});
      when(mockTableDataDescriptor.getCellDataPath(anyInt(), anyInt())).thenReturn(mockTPath);

      assertEquals(RangeProcessor.YES, selector.match(mockCrossFilter, 0, 0));
   }

   // Bug #82915: a group value * resolved at run time ($cell) selects the * group; only a *
   // typed in the range text selects all the groups.
   @Test
   void aRuntimeGroupValueAsteriskSelectsOnlyTheAsteriskGroup() {
      when(mockCrossFilter.moreRows(anyInt())).thenReturn(true, true, false);
      when(mockCrossFilter.getColCount()).thenReturn(3);
      when(mockCrossFilter.getKeyValuePairs(anyInt(), anyInt(), any())).thenAnswer(
         inv -> Map.of("g", (int) inv.getArgument(0) == 0 ? "*" : "East"));
      mockHeaderRow("col1");

      groupSpecs.put("g", new NamedCellRange.GroupSpec((Object) "*"));
      CrosstabGroupSelector selector = CrosstabGroupSelector.getSelector(
         "col1", mockCrossFilter, groupSpecs);
      assertNotNull(selector.getGroupCells(), "the * group was dropped as a wildcard");
      assertEquals(Set.of(new Point(0, 0), new Point(1, 0), new Point(2, 0)),
                   new HashSet<>(selector.getGroupCells()));

      groupSpecs.put("g", new NamedCellRange.GroupSpec("*"));
      selector = CrosstabGroupSelector.getSelector("col1", mockCrossFilter, groupSpecs);
      // no group left: every cell of the column is eligible
      assertNull(selector.getGroupCells());
   }

   // Helper methods
   private void setupGroupSpec(String groupName, String value, boolean isByValue) {
      NamedCellRange.GroupSpec mockSpec = mock(NamedCellRange.GroupSpec.class);
      when(mockSpec.getValue()).thenReturn(value);
      when(mockSpec.isByValue()).thenReturn(isByValue);
      groupSpecs.put(groupName, mockSpec);
   }

   private void setupWildcardGroupSpec(String groupName) {
      NamedCellRange.GroupSpec mockSpec = mock(NamedCellRange.GroupSpec.class);
      when(mockSpec.getValue()).thenReturn("*");
      when(mockSpec.isByValue()).thenReturn(true);
      when(mockSpec.isWildCard()).thenReturn(true);
      groupSpecs.put(groupName, mockSpec);
   }

   private void mockCrossFilterBehavior(int colCount, Map<Object, Object> keyValuePairs) {
      when(mockCrossFilter.moreRows(anyInt())).thenReturn(true, true, false);
      when(mockCrossFilter.getColCount()).thenReturn(colCount);
      when(mockCrossFilter.getKeyValuePairs(anyInt(), anyInt(), any())).thenReturn(keyValuePairs);
   }

   private void mockHeaderRow(String headerName) {
      when(mockCrossFilter.getRowHeaderCount()).thenReturn(1);
      when(mockCrossFilter.getRowHeader(0)).thenReturn(headerName);
   }
}
