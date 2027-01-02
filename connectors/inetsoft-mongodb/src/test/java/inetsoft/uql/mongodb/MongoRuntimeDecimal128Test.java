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
package inetsoft.uql.mongodb;

import com.mongodb.MongoClient;
import com.mongodb.client.*;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XTableNode;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #85661, a Decimal128 is a Number, so it was put in the table as the plugin's own class.
 * A swapped out block could not be read back by the core, which can't see that class, and every
 * cell turned null.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
class MongoRuntimeDecimal128Test {
   @Test
   void decimalColumnIsReadBackAfterSwap() throws Exception {
      List<Document> docs = new ArrayList<>();
      BigDecimal first = new BigDecimal("211.4625");

      for(int i = 0; i < 200; i++) {
         docs.add(new Document("total", new Decimal128(first.add(BigDecimal.valueOf(i)))));
      }

      XTableNode data = runQuery(docs);
      assertEquals(XSchema.DOUBLE, Tool.getDataType(data.getType(0)));
      Object[][] rows = swapOutAndRead(data);

      double sum = 0;
      int count = 0;

      for(Object[] row : rows) {
         if(row[0] != null) {
            sum += ((Number) row[0]).doubleValue();
            count++;
         }
      }

      assertEquals(200, count);
      assertEquals(62192.50, sum, 1e-6);
   }

   @Test
   void valuesWithoutBigDecimalFormAreKept() throws Exception {
      List<Document> docs = new ArrayList<>();

      for(String text : new String[] { "NaN", "Infinity", "-Infinity", "1.5" }) {
         docs.add(new Document("v", Decimal128.parse(text)));
      }

      XTableNode data = runQuery(docs);
      assertEquals(Double.class, data.getType(0));
      Object[][] rows = swapOutAndRead(data);

      assertEquals(Double.NaN, rows[0][0]);
      assertEquals(Double.POSITIVE_INFINITY, rows[1][0]);
      assertEquals(Double.NEGATIVE_INFINITY, rows[2][0]);
      assertEquals(1.5d, rows[3][0]);
   }

   @Test
   void negativeZeroDoesNotTurnTheColumnIntoDouble() throws Exception {
      List<Document> docs = Arrays.asList(
         new Document("v", Decimal128.parse("-0.00")),
         new Document("v", Decimal128.parse("9999999999999999.99")));

      XTableNode data = runQuery(docs);
      assertEquals(BigDecimal.class, data.getType(0));
      assertEquals(XSchema.DOUBLE, Tool.getDataType(data.getType(0)));
      assertTrue(data.next());
      assertEquals(new BigDecimal("0.00"), data.getObject(0));
      Object[][] rows = swapOutAndRead(data);

      // by default the server's column returns a value a double holds exactly as a Double
      assertEquals(0d, ((Number) rows[0][0]).doubleValue());
      assertEquals(new BigDecimal("9999999999999999.99"), rows[1][0]);
   }

   @Test
   void extremeValuesKeepTheirDigits() throws Exception {
      // 34 digits, and exponents far outside of the double range
      String[] texts = { "9999999999999999999999999999999999", "1E+6000", "1E-6000" };
      List<Document> docs = new ArrayList<>();

      for(String text : texts) {
         docs.add(new Document("v", Decimal128.parse(text)));
      }

      XTableNode data = runQuery(docs);

      for(String text : texts) {
         assertTrue(data.next());
         assertEquals(new BigDecimal(text), data.getObject(0));
      }

      Object[][] rows = swapOutAndRead(data);
      assertEquals(new BigDecimal(texts[0]), rows[0][0]);
      assertEquals(Double.POSITIVE_INFINITY, ((Number) rows[1][0]).doubleValue());
      assertEquals(0d, ((Number) rows[2][0]).doubleValue());
   }

   @Test
   void mixedNestedAndArrayValuesKeepTheirTypes() throws Exception {
      List<Document> docs = Arrays.asList(
         new Document("mixed", 1)
            .append("sub", new Document("amount", Decimal128.parse("2.50")))
            .append("list", Arrays.asList(Decimal128.parse("3.10"), Decimal128.parse("-0"))),
         new Document("mixed", 2.5d),
         new Document("mixed", Decimal128.parse("3.25")));

      XTableNode data = runQuery(docs);
      assertEquals("mixed", data.getName(0));
      assertEquals("sub.amount", data.getName(1));
      assertEquals("list", data.getName(2));
      assertEquals(Double.class, data.getType(0));
      assertEquals(String.class, data.getType(2));
      Object[][] rows = swapOutAndRead(data);

      assertEquals(1d, rows[0][0]);
      assertEquals(2.5d, rows[1][0]);
      assertEquals(3.25d, rows[2][0]);
      assertEquals(2.5d, ((Number) rows[0][1]).doubleValue());
      assertEquals("[3.10, -0]", rows[0][2]);
   }

   @Test
   void typedColumnsConvertDecimals() {
      List<Document> docs = Arrays.asList(
         new Document("s", Decimal128.parse("3.10")).append("i", Decimal128.parse("12.7")));
      MongoQuery query = query("{aggregate:'t', pipeline:[]}", docs);
      query.setColumnType("s", XSchema.STRING);
      query.setColumnType("i", XSchema.INTEGER);
      XTableNode data = new MongoRuntime().runQuery(query, new VariableTable());

      assertTrue(data.next());
      assertEquals("3.1", data.getObject(0));
      assertEquals(12, data.getObject(1));
   }

   @Test
   void distinctCommandValuesAreReadBackAfterSwap() throws Exception {
      MongoDatabase db = mock(MongoDatabase.class);
      when(db.runCommand(any(Document.class))).thenReturn(new Document(
         "values", new ArrayList<>(Arrays.asList(Decimal128.parse("1.25")))));
      XTableNode data = runQuery(db, "{distinct:'t', key:'total'}");

      assertEquals(1.25d, ((Number) swapOutAndRead(data)[0][0]).doubleValue());
   }

   private XTableNode runQuery(List<Document> docs) {
      return new MongoRuntime().runQuery(query("{aggregate:'t', pipeline:[]}", docs),
                                         new VariableTable());
   }

   private XTableNode runQuery(MongoDatabase db, String text) {
      return new MongoRuntime().runQuery(query(db, text), new VariableTable());
   }

   @SuppressWarnings("unchecked")
   private MongoQuery query(String text, List<Document> docs) {
      MongoDatabase db = mock(MongoDatabase.class);
      MongoCollection<Document> collection = mock(MongoCollection.class);
      AggregateIterable<Document> result = mock(AggregateIterable.class);
      when(db.getCollection("t")).thenReturn(collection);
      when(collection.aggregate(anyList())).thenReturn(result);
      doAnswer(invocation -> {
         Consumer<Document> consumer = invocation.getArgument(0);
         docs.forEach(consumer);
         return null;
      }).when(result).forEach(any(Consumer.class));

      return query(db, text);
   }

   private MongoQuery query(MongoDatabase db, String text) {
      MongoDataSource dataSource = mock(MongoDataSource.class);
      MongoClient client = mock(MongoClient.class);
      when(dataSource.getDB()).thenReturn("test");

      try {
         when(dataSource.getMongoClient()).thenReturn(client);
      }
      catch(Exception ex) {
         throw new IllegalStateException(ex);
      }

      when(client.getDatabase("test")).thenReturn(db);

      MongoQuery query = new MongoQuery();
      query.setDataSource(dataSource);
      query.setQueryString(text);
      return query;
   }

   /**
    * Put each column of the table in the column the server stores it in, swap it out and read it
    * back. The server's classes are loaded without the driver, as in the server, so that a value
    * of a driver class can't be read back.
    */
   private Object[][] swapOutAndRead(XTableNode data) throws Exception {
      List<Object[]> values = new ArrayList<>();
      data.rewind();

      while(data.next()) {
         Object[] row = new Object[data.getColCount()];

         for(int c = 0; c < row.length; c++) {
            row[c] = data.getObject(c);
         }

         values.add(row);
      }

      Object[][] rows = new Object[values.size()][data.getColCount()];
      Thread thread = Thread.currentThread();
      ClassLoader original = thread.getContextClassLoader();

      try(URLClassLoader server = createServerLoader()) {
         thread.setContextClassLoader(server);
         Class<?> columnClass = server.loadClass("inetsoft.uql.table.XObjectColumn");
         Class<?> creatorClass = server.loadClass("inetsoft.uql.table.XTableColumnCreator");
         Class<?> columnType = server.loadClass("inetsoft.uql.table.XTableColumn");
         Class<?> swappableType = server.loadClass("inetsoft.uql.table.AbstractTableColumn");
         provideSwapper(server);

         for(int c = 0; c < data.getColCount(); c++) {
            Object creator = columnClass.getMethod("getCreator", Class.class)
               .invoke(null, data.getType(c));
            Object column = creatorClass.getMethod("createColumn", char.class, char.class)
               .invoke(creator, (char) 128, (char) 1024);
            Method add = columnType.getMethod("addObject", Object.class);

            for(Object[] row : values) {
               Object replacement = add.invoke(column, row[c]);
               column = replacement != null ? replacement : column;
            }

            ByteBuffer buffer = (ByteBuffer) swappableType.getMethod("copyToBuffer").invoke(column);
            assertNotNull(buffer, "column was not written");
            columnType.getMethod("invalidate").invoke(column);
            swappableType.getMethod("copyFromBuffer", ByteBuffer.class).invoke(column, buffer);
            Method get = columnType.getMethod("getObject", int.class);

            for(int r = 0; r < rows.length; r++) {
               rows[r][c] = get.invoke(column, r);
            }
         }
      }
      finally {
         thread.setContextClassLoader(original);
      }

      return rows;
   }

   // the loaded core has no Spring context, a column only needs the swapper and the properties
   private static void provideSwapper(ClassLoader server) throws Exception {
      Object swapper = mock(server.loadClass("inetsoft.util.swap.XSwapper"));
      Class<?> propertiesClass = server.loadClass("inetsoft.sree.PropertiesEngine");
      // the server's properties decide how a column stores a BigDecimal
      Object properties = mock(propertiesClass, invocation ->
         "getProperty".equals(invocation.getMethod().getName()) ?
            SreeEnv.getProperty(invocation.getArgument(0)) : RETURNS_DEFAULTS.answer(invocation));
      Class<?> contextClass = server.loadClass("org.springframework.context.ApplicationContext");
      // getBean(Class) is the only method a column needs
      Object context = Proxy.newProxyInstance(
         server, new Class<?>[] { contextClass },
         (proxy, method, args) -> args[0] == propertiesClass ? properties : swapper);
      Class<?> configClass = server.loadClass("inetsoft.util.ConfigurationContext");
      configClass.getMethod("setApplicationContext", contextClass)
         .invoke(configClass.getMethod("getContext").invoke(null), context);
   }

   private static URLClassLoader createServerLoader() throws Exception {
      String path = System.getProperty("surefire.test.class.path",
                                       System.getProperty("java.class.path"));
      List<URL> urls = new ArrayList<>();

      for(String entry : path.split(File.pathSeparator)) {
         if(!new File(entry).getName().startsWith("mongo")) {
            urls.add(Path.of(entry).toUri().toURL());
         }
      }

      URLClassLoader loader =
         new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
      assertThrows(ClassNotFoundException.class,
                   () -> loader.loadClass(Decimal128.class.getName()));
      return loader;
   }
}
