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
package inetsoft.web.composer.ws.dialog;

import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.TabularTableAssembly;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.UserVariable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The columns of a table with variables are loaded when a worksheet is opened only if the table
 * has no saved columns; otherwise the load is left until after the worksheet is shown.
 */
@Tag("core")
class VariableInputDialogServiceColumnRefreshTest {
   private static TabularTableAssembly table(boolean variables, String... columns) {
      TabularTableAssembly assembly = mock(TabularTableAssembly.class);
      ColumnSelection selection = new ColumnSelection();

      for(String column : columns) {
         selection.addAttribute(new ColumnRef(new AttributeRef(null, column)));
      }

      when(assembly.getColumnSelection()).thenReturn(selection);
      when(assembly.getAllVariables()).thenReturn(
         variables ? new UserVariable[] { new UserVariable("site") } : new UserVariable[0]);
      return assembly;
   }

   @Test
   void savedColumnsAreNotLoadedOnFirstOpen() {
      assertTrue(VariableInputDialogService.isColumnRefreshDeferred(table(true, "a", "b"), true));
   }

   @Test
   void tableWithoutSavedColumnsStillLoadsOnFirstOpen() {
      assertFalse(VariableInputDialogService.isColumnRefreshDeferred(table(true), true));
   }

   @Test
   void laterParameterChangesAlwaysLoad() {
      assertFalse(VariableInputDialogService.isColumnRefreshDeferred(table(true, "a", "b"), false));
   }

   @Test
   void tableWithoutVariablesIsNotAffected() {
      assertFalse(VariableInputDialogService.isColumnRefreshDeferred(table(false, "a"), true));
   }

   @Test
   void columnNamesFollowTheSelection() {
      assertEquals(java.util.List.of("a", "b"),
                   VariableInputDialogService.columnNames(table(true, "a", "b")));
   }
}
