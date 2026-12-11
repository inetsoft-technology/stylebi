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

package inetsoft.uql.util;

import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.concurrent.*;

/**
 * Bug #81000, a streamed {@link XNodeTable} whose header phase fails must complete, so a reader
 * waiting for rows is released and sees the load exception.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class, PluginsTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class XNodeTableHeaderFailureTest {
   @AfterEach
   void restore() {
      if(oldStreaming == null) {
         SreeEnv.remove("replet.streaming");
      }
      else {
         SreeEnv.setProperty("replet.streaming", oldStreaming);
      }
   }

   @BeforeEach
   void save() {
      oldStreaming = SreeEnv.getProperty("replet.streaming");
   }

   @Test
   void streamingHeaderFailureReleasesReader() throws Exception {
      checkReleased("true");
   }

   @Test
   void nonStreamingHeaderFailureReleasesReader() throws Exception {
      checkReleased("false");
   }

   private void checkReleased(String streaming) throws Exception {
      SreeEnv.setProperty("replet.streaming", streaming);
      XNodeTable table = new XNodeTable(new FailingHeaderNode());
      ExecutorService executor = Executors.newSingleThreadExecutor();

      try {
         Future<Boolean> reader = executor.submit(() -> table.moreRows(0));
         Boolean more;

         try {
            more = reader.get(10, TimeUnit.SECONDS);
         }
         catch(TimeoutException ex) {
            table.cancel();
            throw new AssertionError("reader blocked in moreRows(0) after the header phase failed");
         }

         Assertions.assertFalse(more);
         Assertions.assertNotNull(table.getLoadException());
         Assertions.assertEquals("header failure", table.getLoadException().getMessage());
         Assertions.assertTrue(table.isCancelled());
      }
      finally {
         executor.shutdownNow();
      }
   }

   /** A node whose column name cannot be read, after a delay so the reader is already waiting. */
   private static final class FailingHeaderNode extends XTableNode {
      @Override
      public boolean next() {
         return false;
      }

      @Override
      public int getColCount() {
         return 1;
      }

      @Override
      public String getName(int col) {
         try {
            Thread.sleep(300);
         }
         catch(InterruptedException ignore) {
            Thread.currentThread().interrupt();
         }

         throw new RuntimeException("header failure");
      }

      @Override
      public Class getType(int col) {
         return Integer.class;
      }

      @Override
      public Object getObject(int col) {
         return null;
      }

      @Override
      public XMetaInfo getXMetaInfo(int col) {
         return null;
      }

      @Override
      public boolean rewind() {
         return false;
      }

      @Override
      public boolean isRewindable() {
         return false;
      }

      @Override
      public void close() {
      }
   }

   private String oldStreaming;
}
