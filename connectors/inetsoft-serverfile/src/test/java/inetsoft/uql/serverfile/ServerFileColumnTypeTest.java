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
package inetsoft.uql.serverfile;

import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.tabular.ColumnDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83223, #83253: Load File types the columns of a text file from its rows, not from the
 * first data row. The header read on every query run still reads one row, since it only needs
 * the column names and count.
 */
class ServerFileColumnTypeTest {
   @BeforeEach
   void setUp() throws IOException {
      root = Files.createDirectories(temp.resolve("data"));
      ServerFileDataSource ds = new ServerFileDataSource();
      ds.setName("files");
      ds.setFile(root.toFile());
      query = new ServerFileQuery();
      query.setDataSource(ds);
      query.setDelimiter(",");
   }

   // #83223
   @Test
   void emptyFirstCellOfATextColumnIsAString() throws IOException {
      load("orders.csv", "OrderId,Amount,Note\nO-1001,10.5,\nO-1002,20,\"Gift wrap, red\"\n" +
         "O-1003,30,\nO-1007,40,Return\n");

      assertEquals("string", type("Note"));
      assertEquals("double", type("Amount"));
   }

   // #83253
   @Test
   void laterDecimalAndLaterTextAreTyped() throws IOException {
      load("budget.txt", "Department,Feb,ShipDays\nMarketing,15000,3\nOperations,8500.5,TBD\n");

      assertEquals("double", type("Feb"));
      assertEquals("string", type("ShipDays"));
   }

   @Test
   void runTimeHeaderReadUsesOneRow() throws IOException {
      File file = load("budget.csv", "Department,Feb\nMarketing,15000\nOperations,8500.5\n");
      XTypeNode header = ServerFileUtil.getTextHeader(file, "UTF8", ",", true, true);

      assertEquals(2, header.getChildCount());
      assertEquals("Feb", header.getChild(1).getName());
      assertEquals("integer", ((XTypeNode) header.getChild(1)).getType());
   }

   private File load(String name, String text) throws IOException {
      File file = Files.writeString(root.resolve(name), text).toFile();
      query.setFileFolder(file);
      return file;
   }

   private String type(String name) {
      for(ColumnDefinition column : ServerFileUtil.getColumnDefinition(query)) {
         if(name.equals(column.getName())) {
            return column.getType().type();
         }
      }

      fail("No column " + name);
      return null;
   }

   @TempDir
   Path temp;
   private Path root;
   private ServerFileQuery query;
}
