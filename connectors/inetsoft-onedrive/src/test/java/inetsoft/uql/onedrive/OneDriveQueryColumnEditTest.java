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
package inetsoft.uql.onedrive;

import inetsoft.uql.tabular.ColumnDefinition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83574: the query dialog calls setExcelSheet on every refresh and on OK. For a text file
 * that reloaded the columns from the file and replaced the edits of the user.
 */
class OneDriveQueryColumnEditTest {
   @Test
   void textFileKeepsColumnEditsWhenSheetIsSetAgain() {
      OneDriveQuery query = new OneDriveQuery();
      query.setPath("data.csv");
      ColumnDefinition[] edited = { new ColumnDefinition() };
      edited[0].setName("Zip");
      edited[0].setAlias("Postcode");
      query.setColumns(edited);

      query.setExcelSheet(null);

      assertSame(edited, query.getColumns());
      assertEquals("Postcode", query.getColumns()[0].getAlias());
   }

   @Test
   void unchangedExcelSheetKeepsColumnEdits() {
      OneDriveQuery query = new OneDriveQuery();
      query.setPath("data.xlsx");
      query.setExcelSheet("Sheet1");
      ColumnDefinition[] edited = { new ColumnDefinition() };
      query.setColumns(edited);

      query.setExcelSheet("Sheet1");

      assertSame(edited, query.getColumns());
   }
}
