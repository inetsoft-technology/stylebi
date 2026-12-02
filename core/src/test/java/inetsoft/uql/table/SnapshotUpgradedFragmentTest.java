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
package inetsoft.uql.table;

import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.XTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.util.XEmbeddedTable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83067: a snapshot of a table with a long/int column whose later fragment was replaced
 * by an object column (value out of range) must be read back with the exact values; the
 * snapshot holds one column type for all the fragments of a column.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  SnapshotUpgradedFragmentTest.StorageConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SnapshotUpgradedFragmentTest {
   private static final BigInteger MAX_U64 = new BigInteger("18446744073709551615");
   private static final int ROWS = 8192 * 2 + 50;

   @Test
   void upgradedFragmentSurvivesTheSnapshot() throws Exception {
      XSwappableTable table = createTable(8192 + 10, 8192 * 2 + 5);

      try {
         assertTrue(table.isObjectColumn(0));
         assertTrue(table.isObjectColumn(1));

         String xml = writeEmbeddedData(createAssembly(table));
         assertFalse(xml.contains("creator=\"inetsoft.uql.table.XBILongColumn\""));
         assertFalse(xml.contains("creator=\"inetsoft.uql.table.XIntegerColumn\""));
         XSwappableTable reloaded = reload(xml);

         assertEquals(ROWS, reloaded.getRowCount());

         for(int i = 1; i < ROWS; i++) {
            Object expected0 = i == 8192 + 10 ? MAX_U64 : (Object) Long.valueOf(i);
            Object expected1 = i == 8192 * 2 + 5 ? (Object) 4294967295L : (Object) Integer.valueOf(i);
            assertEquals(expected0, reloaded.getObject(i, 0), "bigint row " + i);
            assertEquals(expected1, reloaded.getObject(i, 1), "int row " + i);
         }
      }
      finally {
         table.dispose();
      }
   }

   /** Control: a table without an upgraded fragment is saved and read back as before. */
   @Test
   void inRangeTableKeepsThePrimitiveColumnsInTheSnapshot() throws Exception {
      XSwappableTable table = createTable(-1, -1);

      try {
         assertFalse(table.hasObjectColumns());

         String xml = writeEmbeddedData(createAssembly(table));
         // the header names the creators of the columns, as before
         assertTrue(xml.contains("creator=\"inetsoft.uql.table.XBILongColumn\""));
         assertTrue(xml.contains("creator=\"inetsoft.uql.table.XIntegerColumn\""));
         XSwappableTable reloaded = reload(xml);
         assertEquals(ROWS, reloaded.getRowCount());
         assertEquals(8192L + 10, reloaded.getObject(8192 + 10, 0));
         assertEquals(8192 + 10, reloaded.getObject(8192 + 10, 1));
      }
      finally {
         table.dispose();
      }
   }

   private static XSwappableTable createTable(int bigRow, int bigIntRow) {
      XSwappableTable table = new XSwappableTable(
         new XTableColumnCreator[] { XBILongColumn.getCreator(), XIntegerColumn.getCreator() });
      table.addRow(new Object[] { "id", "iv" });

      for(int i = 1; i < ROWS; i++) {
         table.addRow(new Object[] {
            i == bigRow ? MAX_U64 : BigInteger.valueOf(i),
            i == bigIntRow ? (Object) 4294967295L : (Object) Long.valueOf(i) });
      }

      table.complete();
      return table;
   }

   private static SnapshotEmbeddedTableAssembly createAssembly(XSwappableTable table) {
      Worksheet ws = new Worksheet();
      SnapshotEmbeddedTableAssembly assembly = new SnapshotEmbeddedTableAssembly(ws, "T83067");
      ws.addAssembly(assembly);
      assembly.setEmbeddedData(new XEmbeddedTable(table));
      return assembly;
   }

   private static String writeEmbeddedData(SnapshotEmbeddedTableAssembly assembly)
      throws Exception
   {
      Method method = SnapshotEmbeddedTableAssembly.class
         .getDeclaredMethod("writeEmbeddedData", PrintWriter.class);
      method.setAccessible(true);
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      method.invoke(assembly, writer);
      writer.flush();
      return buf.toString();
   }

   /**
    * Parse the saved XML into a new assembly and load its table from the saved data files.
    */
   private static XSwappableTable reload(String xml) throws Exception {
      String doc = "<root>" + xml + "</root>";
      Element root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
         .parse(new ByteArrayInputStream(doc.getBytes(StandardCharsets.UTF_8)))
         .getDocumentElement();
      SnapshotEmbeddedTableAssembly assembly =
         new SnapshotEmbeddedTableAssembly(new Worksheet(), "T83067r");
      Method method = SnapshotEmbeddedTableAssembly.class
         .getDeclaredMethod("parseEmbeddedData", Element.class);
      method.setAccessible(true);
      method.invoke(assembly, root);
      // the constructor sets an empty in-memory table, load the saved one instead
      Field stable = SnapshotEmbeddedTableAssembly.class.getDeclaredField("stable");
      stable.setAccessible(true);
      stable.set(assembly, null);

      XSwappableTable table = assembly.getTable();
      table.moreRows(XTable.EOT);
      return table;
   }

   @Configuration
   static class StorageConfiguration {
      @Bean
      public EmbeddedTableStorage embeddedTableStorage(BlobStorageManager manager) {
         return new EmbeddedTableStorage(manager);
      }
   }
}
