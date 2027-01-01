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
package inetsoft.uql.service;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XDataSource;
import inetsoft.uql.XNode;
import inetsoft.uql.jdbc.ConnectionPoolFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #86431: {@link XEngine#getHeldMetaData} reads what is held and never connects (criteria 20a,
 * 20b), and a cached failure counts as not held.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class XEngineHeldMetaDataTest {
   @Autowired
   private Cluster cluster;
   private String savedMetadataDir;

   @BeforeEach
   void saveMetadataDir() {
      savedMetadataDir = SreeEnv.getProperty("inetsoft.metadata.dir");
   }

   @AfterEach
   void restoreMetadataDir() {
      if(savedMetadataDir == null) {
         SreeEnv.remove("inetsoft.metadata.dir");
      }
      else {
         SreeEnv.setProperty("inetsoft.metadata.dir", savedMetadataDir);
      }
   }

   private static class TestEngine extends XEngine {
      final AtomicInteger invocationCount = new AtomicInteger();
      volatile boolean fail;

      TestEngine(Cluster cluster) {
         super(cluster, null, mock(DataSourceRegistry.class), mock(ConnectionPoolFactory.class));
      }

      @Override
      protected XNode getMetaDataInternal(Object session, XDataSource dx, XNode mtype)
         throws Exception
      {
         invocationCount.incrementAndGet();

         if(fail) {
            throw new java.sql.SQLException("simulated database outage");
         }

         XNode result = new XNode("TABLETYPES");
         result.addChild(new XNode("TABLE"));
         return result;
      }

      @Override
      protected void startMetaDataCacheWrite(Runnable write) {
         // the disk copy is not part of these tests
      }
   }

   private static XDataSource source(String name) {
      XDataSource dx = mock(XDataSource.class);
      when(dx.getFullName()).thenReturn(name);
      when(dx.isFromPortal()).thenReturn(true);
      return dx;
   }

   private static XNode types() {
      XNode mtype = new XNode();
      mtype.setAttribute("type", "TABLETYPES");
      return mtype;
   }

   @Test
   void returnsOnlyWhatIsHeld(@TempDir Path tempDir) throws Exception {
      SreeEnv.setProperty("inetsoft.metadata.dir", tempDir.toString());
      TestEngine engine = new TestEngine(cluster);
      XDataSource dx = source("Bug86431Held");

      assertNull(engine.getHeldMetaData(dx, types()));
      assertEquals(0, engine.invocationCount.get(), "a held read must not fetch");

      engine.getMetaData(null, dx, types(), true);
      XNode held = engine.getHeldMetaData(dx, types());

      assertNotNull(held);
      assertEquals(1, held.getChildCount());
      assertEquals(1, engine.invocationCount.get());
   }

   @Test
   void aCachedFailureIsNotHeld(@TempDir Path tempDir) throws Exception {
      SreeEnv.setProperty("inetsoft.metadata.dir", tempDir.toString());
      TestEngine engine = new TestEngine(cluster);
      XDataSource dx = source("Bug86431Failed");
      engine.fail = true;

      assertTrue(XEngine.isMetaDataFailure(engine.getMetaData(null, dx, types(), true)));
      assertNull(engine.getHeldMetaData(dx, types()));
   }
}
